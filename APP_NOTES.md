# APP_NOTES — Jarvis

## 2.0.6-PRO (vc171) — Auto provider, khud switch (2026-12-15)
User order: "auto provider or kaam ke anusar khud se switch ho user ko
kch ptaa na chle... koi Kami h to pura kr do".
Skills dono: superpowers brainstorming/writing-plans/systematic-
debugging/TDD/verification + gstack office-hours/autoplan/review/qa/
ship (markdown-only). Plan: workspace work/CHECKLIST_2.0.6.md.

- **Auto engine (BrainAuto):** kaam dekh kar provider+mode kram khud —
  chat/decide/executor Gemini->ChatGPT; research/details Gemini->
  ChatGPT->AI Mode guest; code/website/long-term ChatGPT->Gemini;
  live-info AI Mode guest pehle; image Gemini->Flow login->ChatGPT
  login; video Flow login (ekmatra, lane_busy retry); file AI Mode
  guest->login raste. Settings choice sirf pehla pasandeeda, default
  provider Auto + mode Auto (naya); purani explicit choice bani rehti.
- **Khud switch:** fail/quota/timeout/human/khaali jawab par agla
  rasta khud, phir BYOK fallback (key ho to; file bhi ab BYOK text
  fallback). User ko sirf jawab; provider/mode naam chat line se
  hataye; sab fail tabhi ek saaf line, "dusra provider chuno" kabhi
  nahi. Login sach me chahiye (video) tabhi login ki baat.
- **Health/cooldown yaad:** quota 6h, login/human 30m, timeout/
  unavailable/khaali 10m, lane_busy 2m peeche; prefs me persist,
  restart ke baad bhi yaad; safalta par saaf. Sab cooldown ho to
  sabse pehle khulne wala pehle — rasta kabhi khaali nahi.
- **Samay budget:** kul budget + per-attempt cap, pehla atke to
  dusre ke liye samay bache (chat kul 120s, pehla cap 50s).
- **Kami fix:** video guest pehle-se-mana hata (login session khud
  try), Flow-image guest par Gemini guest khud, video fail par
  browser fallback ab rukta nahi, decide/analyze fail par Auto
  backup, khaali success ab fail maan kar switch.
- **Executor** BYOK tez lane waisa hi; key na ho Brain-only label.
- **Sach seema:** asal provider/quota/login vyavhaar phone par hi
  sabit; video ka dusra provider hai hi nahi. Delivered != phone-
  verified. Install OVER old, uninstall kabhi nahi.

## 2.0.5-PRO (vc170) — Brain hybrid, bina key (2026-12-15)
User faisla: Hybrid — Brain naya provider "Brain, bina key".
Skills dono: superpowers brainstorming/writing-plans/TDD/systematic-
debugging/verification + gstack spec/qa/review/ship (markdown-only).
Plan: workspace work/CHECKLIST_2.0.5.md (har order shabd-dar-shabd).

- **SDK pura Jarvis ke andar:** embedded AAR v0.4.6 app/libs me, koi
  alag app nahi. BrainClient (node app) jaan-bujh kar nahi. Saare
  function: init/keepAlive/login/loggedIn/state, chat (simple/
  provider-mode/settings/profile), decide, image/video (simple/
  settings), chatWithFiles/Guest/Uris, analyze, section,
  flowSettings, library, selfHelp, command/commandPlan, control,
  version, replyText/resultFiles, gadbadiReport, killAll.
- **Chaaro provider + dono mode user choice:** Auto/ChatGPT/Gemini/
  Flow/AI Mode chips + Login/Guest chips settings Brain card me.
  Sahi jagah: ChatGPT/Gemini chat/research/code/long-term login+guest,
  Flow video/image login, AI Mode live-info/file guest.
- **Routing:** chat/research/decide/long-term/website plan/code/
  details/image/video/live-info/file Brain lane; executor BYOK;
  key na ho Brain-only imaandaar label. Brain fail/human/quota par
  saaf Hinglish + BYOK fallback (key ho to), kabhi chup nahi,
  timeout sakht (chat 90s, research 120s, image/file 300s, video 600s).
- **AI Studio key khud ban ke set:** signin user khud (Brain login),
  phir background browser aistudio.google.com/apikey -> Create API
  key -> key sirf memory se prefs me, verify karke; key log/chat/
  hub me kabhi nahi, job extract disk par save nahi. Atke to Brain
  guest helper (selfHelp) salah, allowlist click sirf Create/Get
  API key. Guest API key asal me banti hi nahi (account bina) —
  saaf sach label, jhootha daava nahi. Haath se key box hamesha.
- **Permission:** AAR merge se +2 (FOREGROUND_SERVICE_DATA_SYNC,
  VIBRATE); baaki pehle se the. BrainLoginActivity/BrainService
  exported=false.
- **Sach seema:** asal Brain jawab + asal key banna phone signin se
  hi sabit hoga; licence kagaz nahi hai (bechne se pehle likhit
  adhikar); account restrict risk label settings me saaf.
  Delivered != phone-verified. Install OVER old, uninstall kabhi nahi.

## 2.0.4-PRO (vc169) — samajh+speed+HUD+Context Keeper (2026-12-13)
User order 11:43/11:46/11:47 IST; saboot chat PDF 1142 line-by-line.
Skills (standing rule — har implement/fix me dono): superpowers
systematic-debugging (jad trace pehle), writing-plans (checklist
phase-wise), verification-before-completion (saboot bina daava
nahi); gstack qa (worst-case utterance test), review (diff
hygiene), ship (PR+CI+APK gate). Markdown-only install, degraded
mode — code/hooks nahi chale.

- **Resume purge:** vc169 par ek baar purane adhure/resume section
  (browser_tasks/agent_plan/loop_task/run_inbox/task_journal/
  pending need/resume notice/website plan/outbox) saaf; chat se
  fake-You repeat (3+) + process line saaf. Resume sirf explicit
  bolne par; greeting/status/naya kaam kabhi resume nahi; ek
  samay ek kaam, naya purane ko haraaye.
- **Plan/confirm loop band:** plan internal, turant execute;
  'dobara koshish karun?' chat me nahi (khud dusra route);
  'koi bhi/hn kro/confirm/jo bole the/tum khud se karo' = pura
  authorization, khud chun kar karo; YouTube 'chalao' ke baad
  'Chalau?' dobara nahi.
- **Context Keeper asal:** har section ka goal/kyun/pending
  sawaal/aakhri result/next step + long-term facts Store me
  persist (restart-proof), pending-jawab usi kaam se judta hai
  ('kis liye bole' kabhi nahi), section isolation, context pack
  subagent team ko supply.
- **Claim evidence gate:** 'khol diya/chala di/post kar diya'
  bina screen evidence (node/package/pause/URL) imaandaar line
  banta hai. Date/time/day local clock deterministic, search
  kabhi nahi ('date kon sa hai' fix).
- **Samajh pre-route:** screen-describe, status ('kya hua'),
  call-cut, contact fuzzy (emoji/partial — 'Mummy 💝'), joke/
  story seedha sunao, compound + 'phir' multi-step sequence,
  raw utterance search kabhi nahi.
- **Instagram post:** package se seedha (chooser bypass), create
  (+) node, nayi photo khud, caption khud, EK confirm, Share +
  screen evidence; atke to saaf ek line + HUD status.
- **Duplicate/gender/mic:** dedupe window 5 min normalized key,
  ek persona ('kar raha' hi), mic error chat me nahi,
  accessibility ek chhoti line (24h dedupe).
- **Speed:** Swara rate +10% -> +22%, fallback TTS 0.9 -> 1.12,
  per-model LLM timeout 8s -> 5s, intent-router wait 9s -> 4s,
  deterministic route LLM bypass, subagent parallel (async) +
  HUD progress. Latency number FINAL_AUDIT_2.0.4.md me.
- **HUD live status:** HUD ke niche bar — current step +
  subagent kaun kya kar raha, turant update, khali = chhupa.

## 2.0.3-PRO (vc168) — jad-fix (2026-12-13)
User order: "Kro pura sara kch fix" (kaam-test report ke baad).

- **Deterministic pre-route (PreRoute2030):** train/booking/PNR/
  hotel/bus/flight, Cafe (scholarship/certificate/ration/PAN/
  voter/passport/licence…), video ("comedy video chalao"),
  mausam, scrape (URL+data nikalo), caption-lagana aur
  multi-step team kaam ab user ke shabdon se seedha executor
  chalata hai — LLM ko action chunna nahi padta. Chat-mention
  aur negation ("mat book karo") hijack nahi hota. LLM/executor
  fail par route ke hisaab se saaf jawab + agla kadam — Jarvis
  chup kabhi nahi.
- **Subagent auto-trigger:** aam multi-step kaam (2+ alag domain,
  compare X vs Y) bina "subagent" bole team chalata hai.
  Browser/Research ke alawa role asal tool chalate hain:
  Content=CreatorMcp draft+SRT, Memory=document search,
  Cafe/Form=CafeEngine case list, Automation=automation store,
  Triage=notification triage summary, Planner=asal plan,
  Builder=website plan-first dispatch. LLM sirf fallback hai.
- **Caption video par lagana:** Creator tab me video chuno
  (SAF, koi storage permission nahi), caption lines likho,
  "Caption video par lagao" — caption subtitle track asal
  video ke saath judta hai (MediaExtractor+MediaMuxer, re-encode
  nahi), nayi MP4 Movies/JarvisCaption me + SRT saath, share
  button. Output verify hota hai; track na bane to saaf fail +
  SRT. Ye attach hai, burn-in (pixel) nahi — player me CC on
  karne se caption dikhega. Upload approval-gated hi hai.
- **Harness fix:** org.json asal jar classpath me pehle
  (android.jar stub 11/11 fail ki jad thi; CI me pehle se tha),
  Scrape1950 Character.toString(Int) -> toChars (android-34/
  JVM harness me bhi chalta hai, galat codepoint par crash nahi).
  Chat-section/scraping test ab local chalte hain; event-log
  Robolectric test CI me chalta hai.
- **Dead code 10 files:** wire — ContextCompressor (LlmClient
  previous-turn fold), GroundingCheck (AI Mode jawab ke number
  page se jaanch, caveat), ResourceScheduler (phone-exclusive
  subagent seat lock), CafeReceiptPdf (ack par receipt PDF),
  UiContracts ("app me kya kya hai" jawab + validate).
  AppNavigation/TerminalScreen asal me wired the (top-level
  composable, grep false-positive). Hataaye — OmniParserPolicy
  + UiTarsPolicy (evaluation verdict DEFER/REJECT hub-side tha,
  hub endpoint hai hi nahi; nakli wiring imaandaari nahi hoti;
  verdict: DOM/SoM exact hai, model 300MB+ phone par nahi
  fit, hub-side kabhi bane to contract dobara likha jayega) aur
  AppAuthClient + appauth dependency (koi OAuth provider kabhi
  configure nahi hua, Google hub-mediated hai).
- Paisa/PIN/OTP/captcha/send/post gate waisi hi — pre-route
  bhi wahi executor chalata hai jo payment par park karta hai.
