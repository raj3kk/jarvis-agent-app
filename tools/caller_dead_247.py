#!/usr/bin/env python3
"""2.4.7 caller-dead vidhi pakki.
- Comment/string alag: Kotlin line/block comment, string, char,
  triple-string strip karke hi reference ginna — comment me
  naam = alive NAHI.
- Exclusion list script me hi (EXCLUDE_* neeche), bahar ka daava nahi.
- Delete-naam list alag output: sirf wahi naam jo main+test dono me
  0 reference aur exclusion me nahi.
- Duplicate naam: (file, naam) jodi se ginna, sirf naam se nahi.
Tier: A=main0+test0 delete-ummeedvaar, B=main0+test>0 test-only,
C=main>0 alive.
"""
import os, re, sys, collections, json

ROOT = sys.argv[1] if len(sys.argv) > 1 else "."
MAIN = os.path.join(ROOT, "app/src/main/java")
TEST = os.path.join(ROOT, "app/src/test/java")
ANDROID_TEST = os.path.join(ROOT, "app/src/androidTest/java")

# --- Exclusion list (script me pakki) ---
EXCLUDE_NAMES = {
    # lifecycle / framework entry — caller Android/Compose hai
    "onCreate","onStart","onResume","onPause","onStop","onDestroy",
    "onReceive","onStartCommand","onBind","onUnbind","onDestroyView",
    "onViewCreated","onActivityResult","onRequestPermissionsResult",
    "onNewIntent","onConfigurationChanged","onTrimMemory","onLowMemory",
    "onAccessibilityEvent","onInterrupt","onServiceConnected",
    "onKeyEvent","onTouchEvent","onBackPressed","main",
    # JS bridge / WebView caller (string se bulta hai, grep andha)
    "doWork","onServiceDisconnected","onMarkerReached","onPeriodicNotification","onStartTrackingTouch","onStopTrackingTouch","onCaptchaNeeded","onInput","onClick","onSubmit","onMessage","onEvent",
    # serialization / reflection naam
    "toString","hashCode","equals","copy","component1","component2",
    "component3","component4","component5","readResolve","writeReplace",
}
EXCLUDE_ANNOTATIONS = ("@Composable","@JavascriptInterface","@Override",
                       "@OnClick","@Subscribe","@Keep")

def strip_kotlin(src):
    out=[]; i=0; n=len(src)
    while i<n:
        if src.startswith('"""',i):
            j=src.find('"""',i+3); j=n if j<0 else j+3
            inner=src[i+3:max(i+3,j-3)]
            kept=[]
            for m in __import__('re').finditer(
                    r'\$\{([^}]*)\}|\$([A-Za-z_]\w*)', inner):
                kept.append(m.group(1) or m.group(2))
            out.append(' '.join(kept).ljust(j-i)); i=j
        elif src.startswith('//',i):
            j=src.find('\n',i); j=n if j<0 else j
            out.append(' '*(j-i)); i=j
        elif src.startswith('/*',i):
            depth=1; j=i+2
            while j<n and depth:
                if src.startswith('/*',j): depth+=1; j+=2
                elif src.startswith('*/',j): depth-=1; j+=2
                else: j+=1
            out.append(''.join(c if c=='\n' else ' ' for c in src[i:j])); i=j
        elif src[i] in '"\'':
            # string strip, par ${...} template ke andar ka
            # code ASAL caller hai — use rakho, baaki mitao.
            q=src[i]; j=i+1; buf=[' ']
            while j<n:
                if src[j]=='\\':
                    buf.append('  '); j+=2; continue
                if q=='"' and src[j]=='$' and j+1<n and (src[j+1].isalpha() or src[j+1]=='_'):
                    k=j+1
                    while k<n and (src[k].isalnum() or src[k]=='_'):
                        k+=1
                    buf.append(' '+src[j+1:k]+' ')
                    j=k; continue
                if q=='"' and src.startswith('${',j):
                    depth=1; k=j+2
                    while k<n and depth:
                        if src[k]=='{': depth+=1
                        elif src[k]=='}': depth-=1
                        k+=1
                    inner=src[j+2:k-1]
                    buf.append('  '+strip_kotlin(inner)+' ')
                    j=k; continue
                if src[j]==q or src[j]=='\n':
                    buf.append(' '); j+=1; break
                buf.append(' '); j+=1
            out.append(''.join(buf)); i=j
        else:
            out.append(src[i]); i+=1
    return ''.join(out)

def kt_files(base):
    r=[]
    for dp,dn,fn in os.walk(base):
        for f in fn:
            if f.endswith('.kt'): r.append(os.path.join(dp,f))
    return sorted(r)

def load(base):
    d={}
    for p in kt_files(base):
        d[os.path.relpath(p,ROOT)]=strip_kotlin(open(p,encoding='utf-8',errors='replace').read())
    return d

main=load(MAIN); test=load(TEST)
if os.path.isdir(ANDROID_TEST): test.update(load(ANDROID_TEST))

# reference ginti: stripped code me shabd-seema naam
def ref_counts(corpus):
    c=collections.Counter()
    for text in corpus.values():
        for m in re.finditer(r'\b([A-Za-z_][A-Za-z0-9_]*)\b',text):
            c[m.group(1)]+=1
    return c
main_refs=ref_counts(main); test_refs=ref_counts(test)

FUN=re.compile(r'^([ \t]*)(?:(?:public|private|internal|protected|override|'
               r'suspend|inline|abstract|open|final|operator|infix|tailrec|'
               r'external|actual|expect)\s+)*fun\s+(?:<[^>]+>\s+)?'
               r'(?:[A-Za-z_][\w.]*\.)?([A-Za-z_][A-Za-z0-9_]*)\s*\(',re.M)

defs=[]
for path,text in main.items():
    lines=text.split('\n')
    for m in FUN.finditer(text):
        name=m.group(2)
        line=text[:m.start()].count('\n')+1
        # definition khud 1 reference hai — ghatao
        mr=main_refs[name]-1; tr=test_refs[name]
        # usi file ke andar ke caller alag note (duplicate naam kinara)
        same=len(re.findall(r'\b'+re.escape(name)+r'\b',text))-1
        ann=lines[line-2] if line>=2 else ''
        excluded = (name in EXCLUDE_NAMES or
                    any(a in ann for a in EXCLUDE_ANNOTATIONS) or
                    'override' in text[m.start():m.start()+60])
        defs.append(dict(file=path,line=line,name=name,main_refs=mr,
                         test_refs=tr,same_file=same,excluded=excluded))

# duplicate naam: ek naam kai file me — reference kiski hai pakka nahi,
# aise naam delete list me NAHI (sach kinara)
name_files=collections.defaultdict(set)
for d in defs: name_files[d['name']].add(d['file'])
for d in defs: d['duplicate']=len(name_files[d['name']])>1

tierA=[d for d in defs if not d['excluded'] and not d['duplicate']
       and d['main_refs']==0 and d['test_refs']==0]
tierB=[d for d in defs if not d['excluded']
       and d['main_refs']==0 and d['test_refs']>0]
dup_dead=[d for d in defs if d['duplicate'] and not d['excluded']
          and d['main_refs']==0 and d['test_refs']==0]
excl=[d for d in defs if d['excluded']]

print(f"defs={len(defs)} tierA_delete_ummeedvaar={len(tierA)} "
      f"tierB_test_only={len(tierB)} duplicate_dead_kinara={len(dup_dead)} "
      f"excluded={len(excl)}")
print("\n== DELETE-NAAM LIST (Tier A) ==")
for d in sorted(tierA,key=lambda x:(x['file'],x['line'])):
    print(f"{d['file']}:{d['line']} {d['name']}")
print("\n== TEST-ONLY (Tier B) ==")
for d in sorted(tierB,key=lambda x:(x['file'],x['line'])):
    print(f"{d['file']}:{d['line']} {d['name']} test_refs={d['test_refs']}")
print("\n== DUPLICATE DEAD KINARA (delete nahi, haath jaanch) ==")
for d in sorted(dup_dead,key=lambda x:(x['file'],x['line'])):
    print(f"{d['file']}:{d['line']} {d['name']}")
if '--json' in sys.argv:
    json.dump(dict(tierA=tierA,tierB=tierB,dup=dup_dead),
              open('caller_dead_247.json','w'),indent=1)
