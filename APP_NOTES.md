# APP_NOTES — Jarvis

## 2.4.8-PRO (vc198) — kami jad band, zero nahi (2026-12-21)
Delivered != phone-verified. Install OVER 2.4.7, kabhi
uninstall nahi. partial naam se, zero claim nahi.
- Caller-dead fresh script: Tier-A 48->21, test-only
  211->211 (defs 5932->5913, checker-fix ke baad
  5925 — naye asal def jude, Tier-A/test-only wahi). DELETE 21 + stopDropNote246
  (+fuzzyBest orphan, wakeLockChahiye247,
  runWithTimeout246 superseded). JOD asal caller 6:
  restoreTabsFromStore, stopWatch, sendAudioStreamEnd,
  saveNow, verifyWatchdogGrant, hasCheckpointedTask.
  Baki Tier-A 21 naam se partial, tick nahi:
  rememberDocument, removeListener,
  removeProgressListener, captureMarkedForDisplay,
  deleteCase, runNowMarker, reschedule,
  applySetSchedulerJobId, revokeHudPermission,
  clearPruneNotices, compressImageBytes,
  consoleFixPrompt, deleteDownloadedModels,
  uninstallSkill, recordProactivitySent,
  addSentinelGrant, launchAppOnDisplay,
  makePhoneCallWithReason, isInCallAudioMode,
  deleteHistoryEntry, setCurrentWidth.
- Swara S1 duplicate seed + S2 duplicate toggle-write
  gaya, facade kayam; ginati 34 file/340->336 hit
  (comment scrub/rename nahi).
- jarvis-spike -> jarvis-probe (main me 0). Engine
  19315->19224 (checker-fix baad 19455, gesture
  identity/sample jod):
  E1 postChatLine 167 jodi asal ghata + E2 import 3,
  naye caller/gesture jod jude, move ko ghata nahi gina.
- Wake: onCreate bina-shart acquire hata, signal
  live/engine/mic-loop/wake/one-shot/TTS + 2min grace,
  renewal ACQUIRE asal, ek WakeLock object. Checker
  B-W1 fix: kaam-shuru stamp+refresh (boli/mic-turn/
  wake-command/resume), mic-init ke baad + finish ant
  + onStartCommand ant refresh — turant acquire,
  60s stall intezaar nahi; idle par stamp nahi,
  idle-zero kayam. Idle naap stamp charging +
  reset-bug sudhaar; phone idle naap baki.
- N4: kul 8.5s deadline onReceive-start se, boot
  exception asal naam (TIMEOUT/FAIL/RUKA alag, kaam
  naam sahit), nested timeout hata. Checker B-N1
  fix: ghula purana timeout naam gaya (asal wajah),
  watchdog FAIL asal rasta, der-se-poora worker
  BOOT_248_DER_SE_POORA_* + generation stamp, bacha
  khatm par poora worker isDone se asal natija.
  Atka worker der se poora ho sakta hai — guarantee
  nahi, sync kaam deadline se rukta nahi, partial.
- Joystick fresh fail-closed (snap-null ruk, beech
  interpolation sample 9-point), dusra executor
  JOYSTICK point jaanch + SWIPE validate joda +
  SWIPE/MULTI/JOYSTICK fresh band asal approval param
  se (pre-prompt approval nahi) + label/prompt
  identity (naya sensitive/prompt approval ke baad
  bhi band, beech naya sensitive bhi) + gesture
  ek-baar (retry band). Checker A fix: stopWatch/
  sendAudioStreamEnd turn par nahi, Live band
  (stopLiveInternal, session stop se pehle). Canvas
  keyword ek list
  (Cycle248Policy), sensitive jaanch cap-120 se alag
  poora ped + viewId. Canvas andar-dialog OCR bina
  poora pakad nahi — seema sach kayam.
- Selling Err cap exact 180 (… sahit) + control/
  newline saaf + exact test pin; "paisa mat bhejo"
  kayam. Caller-dead DELETE 25 naam poora-main pin. Download purana
  v2.0.4, hosting user faisla baki, bina haan public
  nahi. YouTube GCP setup user ka, refresh token
  nahi (~55min), phone proof 0 — naam se baki.
  Password/OTP save nahi, captcha visible kayam.
- Phone proof naam se baki: key khana, key dala
  Gemini boli, Achernar, message=awaaz, STOP,
  checklist, login + purani list, wake idle naap,
  tabs restore, joystick fresh.

## 2.4.7-PRO (vc197) — kami jad band, zero nahi (2026-12-21)
Delivered != phone-verified. Install OVER 2.4.6, kabhi
uninstall nahi. partial naam se, zero claim nahi.
- Caller-dead vidhi pakki (tools/caller_dead_247.py):
  comment/string strip, ${} template caller asal, exclusion
  list script me, delete-naam list alag. Sach ginati
  Tier-A 48 / test-only 211 (purani vidhi 230 jhooth thi —
  string-template caller andha tha). Delete asal 4 naam:
  releaseClipboard, turantChale, quotaLine,
  reapplyOnBootAsync (+25s const). Baki 50 naam se partial.
- Wake-lock shart-wala: idle release, renewal sirf kaam
  par, stall tick acquire/release; mic sun raha = kaam.
  Phone idle naap baki partial.
- N4 ek goAsync: Shizuku+watchdog daemon, kul 9s deadline,
  finish ek baar; atka worker guarantee nahi sach line.
- Canvas/swipe/multi fresh recheck teeno gesture par;
  canvas-dialog keyword seema sach naam (node bina dialog
  shabd nahi dikhte), TOCTOU kinara baki.
- Selling Err wajah naam se dikhti hai; app-jod faisla:
  hub ticket hi rasta, app jawab vaada band. Live ready/
  phone proof baki. YouTube GCP kadam + 55min/refresh
  seema Live screen par naam se; setup user ka.
- Epoch marker line-identity (text hash), STOP note kram
  pehle STOP phir chat. Engine 19316->19315 asal ghata
  move-only (ReplyTokens247/ApprovalKind247/isOnline247),
  MainActivity 3648->3593 header import chhant 55.
  Swara facade kayam, ginati 34 file/340 hit wahi —
  asal kam nahi hua, partial naam se (code-hit target
  agla cycle). Dusra executor SWIPE/MULTI/JOYSTICK path
  fresh recheck partial naam se.
- CI floor PREV_VC 183->196 sach gate.
- download hosting user faisla baki, bina haan public
  nahi. Phone proof naam se baki: key khana, key dala
  Gemini boli, Achernar, message=awaaz, STOP, checklist
  89, haath tick, copy, login teen tick + purani list.

## 2.4.6-PRO (vc196) — kami jad band, zero nahi (2026-12-21)
Delivered != phone-verified. Install OVER 2.4.5, kabhi
uninstall nahi. partial naam se, zero claim nahi.
- Selling poora gate paymentLine246 (VPA+gated sach gated
  line, UTR jhooth nahi), vpa_configured gayab = unknown
  Err, retry button; support hub-ticket label sach, app-jod
  jawab backend abhi nahi partial. Live/phone proof baki.
- Canvas fresh sensitive asal jaanch (hardcode false hata,
  unknown package band, canvasGame recheck); swipe/multi
  fresh recheck partial naam se. N4 boot daemon worker +
  Future.get(8s), pending.finish khidki me; atka worker
  rukne ki guarantee nahi sach line me.
- Caller-dead Tier-1 50 delete (280->230 vidhi wahi,
  onInput JS caller exclude naam se); Tier-2 31 +
  test-only 190 partial. Swara facade: voice bahar seedha
  client call 0, file ginti 34 (R7 move se nayi file, coupling simta) partial sach.
- R7 MainActivity 5850->3648 (3 screen move-only alag
  file); Engine kaatna partial. Battery screenParHai
  default false, kul drain naap line (idle alag nahi); wake-lock 4h
  kayam, phone naap baki partial.
- Epoch STOP-drop retry band + sach note, dead field
  hata, markersThik edit-guard seema, key-card Home
  caller, nested popup depth cap 3, YouTube 55min/
  refresh-token sach, GCP kadam user ka.
- Emulator job setup-gradle cache + logcat hamesha;
  checker fix: continue-on-error hata, fail gate me
  dikhega. Checker fix aur: launch khaali fail-closed,
  epoch marker playback/drain STOP par bhi, popup cap
  parameter line, BrainAdapter screen haalat inject
  (test foreground declare, peeche 5x pin), key-card
  do-caller ginti pin. Baki partial naam se: caller-dead
  vidhi comment-alive chhed, Swara 34 file, Engine
  19316, wake-lock idle, Shizuku boot 25s/goAsync,
  canvas-dialog keyword seema.
- download hosting user faisla baki, bina haan public
  nahi. Phone proof naam se baki: key khana, key dala
  Gemini boli, Achernar, message=awaaz, STOP, checklist
  89, haath tick, copy, login teen tick + purani list.

## 2.4.5-PRO (vc195) — caller-dead jad + R7 + kinare (2026-12-21)
Delivered != phone-verified. Install OVER 2.4.4, kabhi
uninstall nahi. partial naam se, zero claim nahi.
- A4+N3 canvasTapAllowed asal caller engine me (canvas
  sensitive payment par band) + tap_screen snapshot race
  fresh jaanch fail-closed. Battery240 pollChale asal
  caller stall-poll me (idle+screen band poll nahi;
  screenParHai default kinara partial). sachLineFor +
  markersThik asal caller. N4 boot runBlocking timeout
  8s fail-closed. STOP hadWork live-tool/fallback ginti
  pehle capture, STOP_TASK live tool asal cancel.
  Bounce dedupe pura text (hash takraav drop band).
- A3 YouTube: galat manual chatId fail-closed (dusri
  chat nahi padhega), postChatReply galat chatId/token
  par API nahi, disconnect polling band, GCP kadam
  screen par; partial naam se: GCP setup user ka,
  Gemini tap stream phone-proof baki. Support: hub
  /support ticket jawab login email, in-app jawab
  backend abhi nahi partial naam se, share-fail sach,
  save commit+read-back. Swara fallback sach (2 speak caller;
  ginati 32 file/245 hit, simatna baki partial), selling skill ginti hub-mel Free 45 kul 84
  (82 purana gaya), daam 999/2999 kayam.
- R7 BrowserScreen 5256->4893, helpers alag file 407
  line sirf move; partial naam se: Engine 19293 aur
  MainActivity 5850 kaatna baki. Key-card settings-origin
  wapas rasta (Home button caller partial). Lambe-step
  watchdog khatm = step shuru nahi Blocked park, aadha
  kata kaam nahi; partial: blocking OkHttp cancel nahi
  sunta. Caller-dead vidhi: top-level naam-ginti,
  test-only ~30, self-only 31, dead-no-ref 1 manifest
  entry; seema naam-based (comment/string gin sakta
  hai) — purani 275 token-ginti se alag vidhi, mel
  naam se partial. Nested popup band+sach kayam,
  epoch-drain shown!=spoken kinara partial.
- download hosting user faisla baki, bina haan public
  nahi. Phone proof naam se baki: key khana, key dala
  Gemini boli, Achernar, message=awaaz, STOP, checklist
  89, haath tick, copy, login teen tick + purani list.


## 2.4.4-PRO (vc194) — Confirm2 gate G1-G6 + kinare (2026-12-21)
Delivered != phone-verified. Install OVER 2.4.3, kabhi
uninstall nahi. Neeche sab code+pure-test saboot hai,
phone proof aakhir me naam se baki — partial naam se,
overclaim nahi.
- G1 popup jar: popup parent tab ke profile me hi
  khulta hai (guest popup guest jar, login/default
  login jar, ajnabi/null profile par popup band sach
  line ke saath); cap par chup band nahi sach line;
  guest tab persist/recently-closed me nahi jata; tab
  id takraav band. Partial naam se: nested popup
  khulta nahi, band + sach line hai; lambe step ke
  beech profile badle to agle kadam par pakda jayega,
  step ke andar nahi.
- G2 tick saboot: Achernar tick asal session awaaz par
  (frame-samay pref par nahi); item12 naam saboot
  jitna "Live awaaz aayi" (live_awaaz), Achernar
  saboot item31 achernar_awaaz alag. G3 arbiter-fail
  par record/track/snapshot/stale token poori safai,
  purana snapshot dobara resume nahi. G4 captcha
  marker ek hi jagah (turnstile/recaptcha/hcaptcha/
  geetest/slider/text/unknown) — headless slider/
  geetest "none" fail-open band; captcha visible,
  khud solve kabhi nahi.
- G5 skill gate fail-closed: ajnabi/khaali/garbage
  gate = approval, explicit none/confirm/approval
  waisa hi; catalog parse par bhi garbage approval
  (normalizeGate), ajnabee isEnabled false, caller-dead
  gateForSkill hata. G6 key khana Command par key-lagi
  haal me bhi pura khana, wahi se badal jayegi;
  consent tick+rok gate kayam.
- P kinare band (scoped): session pehchan token
  (purana onEnded/setupComplete naye session ko nahi
  bandta/dobara nahi banata), pre-line overlap restart
  par cut, STOP_TASK bol-roka asal fallback-speak
  ginti par (stale playbackState andaza gaya),
  STOP_LIVE tick settings-se-chale session par hi
  andaza, cooldown asal 15s sach (60s jhooth gaya) +
  fallback line chat+awaaz dono (shown=spoken kinara
  is hisse me band), liveStartFail dedupe se nahi
  rukta. Partial naam se: hadWork cancel-request
  saboot hai band-hua verify nahi; key-card greeting
  session settings-origin gina jata hai (alag pehchan
  UI extra baki); bounce duplicate wahi line do baar
  bol sakta hai (queue coalesce seemit); epoch-drain
  par restart pal queued reply drop kinara.
- Key/consent/checklist: settings nayi key par Live
  skip wajah line (safalta jhooth nahi), consent
  version+tarikh gate (purana version/aage tarikh
  reject, nayi haan lagegi), record-fail retry bina
  key dobara dale (tick bina nahi), onboarding key
  par Live trigger, dusri screen se badla key/record
  ON_RESUME refresh (key card/onboarding/settings/
  BrainSettings; Brain status rang haalat se),
  AiStudio purani-key verify consent se pehle nahi,
  login item36-38 naam "verify record tick (session
  zinda saboot nahi)", purana ghula login_teeno item7
  band (sirf haath tick), video tick 0-byte par nahi,
  HUD tick shape+container+attached teeno par (window
  phone par dekhna haath ka), decodeAuto cross-item
  signal reject (bina-itemNumber roop hata).
- Browser/cookie/bahari-tab: OwnLane popup transport
  jaanch child banne se pehle (leak band), cookie
  naam segment-exact (xsid me sid nahi) + har profile
  apni fail line (guest fail login safal nahi mitata),
  bahari-tab har kadam se pehle profile dobara jaanch.
  github_pat_ rok/card/log/diagnostic seema {10,} mel.
- Audit N1/N2 band: signalsComplete field gayab =
  false fail-closed; autoReply default OFF, load-fail
  OFF, saved opt-in kayam. N3-N5 partial naam se:
  canvasTapAllowed caller-dead (canvas gate daava
  naam-matra kinara), boot receiver runBlocking
  kinara, selling skill ginti 45/82 hub-mel jaanch
  baki.
- Bache partial naam se: R7 teen badi file Engine
  19,262 / MainActivity 5,736 / BrowserScreen 5,256
  line (audit tip naap 19,262/5,684/5,089 tha, lane
  kaam se do file aur badi) kaatna baki, uske baad
  AgentPlanExecutor 4,568 / LlmClient 4,269 /
  ForegroundService 4,187; A3 token hub lane/Gemini
  awaaz stream/GCP setup user ka; A4 canvas/blur
  phone-check + N3; battery/heat idle phone naap,
  Battery240 caller-dead; support backend jawab app
  me nahi, rok regex-soochi seema; Swara simatna
  partial — ginti 31 file/242 hit, -i 33/338
  (.kt-only naap), asal fallback kayam, VoiceManager
  comment ab fallback sach hai par selling line
  "Awaaz Swara hai" purana sach naam se baki;
  caller-dead token-ginti 275 (186 test-only, 89
  bina-test; vidhi-seema ke saath, har naam alag grep
  bina mara ghoshit nahi) — poori soochi bina band
  daava nahi; download hosting user faisla baki,
  bina haan public nahi, hub /download version ka
  daava live-jaanch bina nahi.
- Phone proof baki naam se: guest popup jar, captcha
  slider visible, Command key-lagi khana + wahi se
  badli, key dala Gemini boli, Achernar awaaz asal
  suni, message=awaaz, STOP asal ruka tick, checklist
  89 + item7 haath tick + 36-38 record tick, consent
  tarikh/version line, record-fail retry, onboarding
  boli, Live-skip wajah, live-fail awaaz, video/HUD
  tick, battery/heat, canvas/blur, a11y kinara +
  purani list — delivered != phone-verified.

## 2.4.3-PRO (vc193) — confirmation1 kami band + kinare (2026-12-20)
Delivered != phone-verified. Install OVER 2.4.2, kabhi uninstall nahi.
- Confirmation1 naam wale band (code+test, phone baki): pending
  greeting har refusal/abort par saaf (stale salaam nahi),
  FallbackWajah 8/8 asal caller (purani wajah line gayi),
  captcha jaanch-fail par captcha daava nahi partial sach,
  STOP tick asal ruka saboot par hi, key khana Command launch
  screen par bhi, nayi key par purana Live session band naya
  session greeting, checklist 89 item (2.3.5 16=18 tick-item,
  2.3.6 slash/plus vidhi se 37, login teen alag tick), popup/
  cookie/bahari-tab fail-closed, consent reset har screen,
  fail banner rang haalat se (fail par hari safalta nahi).
- Async-start STOP par bhi asal-ruka tick milta hai:
  Live start chal raha ho (session abhi bana nahi) aur
  user STOP dabaye to start abort hota hai aur
  stop_ruka tick milta hai; settings Live-off Save par
  tick ab bhi nahi (phone proof baki).
- P2 kinare: browse-null FAILED sach, recheck naya tab nahi,
  browser create-fail asal wajah, token expiry seema mel 30s,
  gh token rok/log seema {10,} mel, stuck-jaanch har second
  screen par, app peeche/screen band ho to 5 second antar
  (battery), stuck pehchan me adhiktam 5s extra deri —
  partial naam se.
- Consent asal record: encrypted vault me tarikh/source/
  version, save+readback safal baad hi, nayi key par purana
  record saaf, backfill kabhi nahi, AiStudio bina consent
  source save refuse. liveStartFail line boli bhi jati hai
  (fallback awaaz, Live prompt me nahi). Swara simta:
  case-naap 31 file/242 hit, -i naap 33/338 (2.4.2 31/249,
  33/344) — partial naam se, asal fallback kayam.
- Bache partial naam se: R7 badi file aur kaatna, A3 token
  hub lane/Gemini awaaz stream/GCP setup, A4 canvas/blur
  phone-check, battery garam/idle phone naap, support
  backend jawab app me, download hosting faisla user pending
  (public bina haan nahi), Signin consent-reset retry kinara,
  text/unknown captcha card false-positive kinara,
  LiveChat fallback latch/queue bypass, chupWajah238
  tautology, Battery240 + SkillMdImporter/SoM1780/
  HinglishEvalSet/StallDetector caller-dead policy,
  selling line "Awaaz Swara hai" purana sach, BrowserSetup
  default-jar accept-setting touch, banner duplicate line,
  purana Live onEnded der-se naye session band kinara,
  pre-line TTS overlap kinara.
- Phone proof baki naam se: Command par key khana dikha,
  key dala Gemini boli, Achernar awaaz, message=awaaz, STOP
  asal ruka tick, checklist 89 screen, login teen alag tick,
  consent record tarikh line, live-fail awaaz suni, captcha
  visible + purani list — delivered != phone-verified.

## 2.4.2-PRO (vc192) — Gemini bole + phone-test checklist (2026-12-20)
Delivered != phone-verified. Install OVER 2.4.1, kabhi uninstall nahi.
- 21:25 Gemini bolna jad fix: key save par Live start trigger
  hi nahi tha, chat bolna Swara primary tha, key khana settings
  me chhupa tha, mic-off par chup refusal tha. Ab: "Gemini API
  key yahan dalo" khana Jarvis Home + AI Brain
  dono jagah, dikhao/chhupao, sach line key hai/nahi (value
  kabhi show/log nahi), key dalte hi Live khud shuru + Achernar
  trained Hinglish pehli awaaz, shown=spoken. Live chale to
  jawab Gemini bole, Swara sirf fallback wajah ke saath
  (Swara ginti 32 file/265 hit -> 31/249). Mic-off/net/key
  fail par sach line + fallback awaaz, chup kabhi nahi.
  Partial naam se: asal awaaz phone par hi sabit hogi.
- 21:13 phone-test checklist app ke andar: section 31 Phone
  Test, number+naam+tick (1-6 hua, 7-34 bacha), asal signal
  par khud tick (key dala, Live awaaz, STOP, SDK jawab, HUD
  draw, video, login state), haath tick alag nishan, copy +
  share ek tap hisaab (key/OTP/personal kabhi nahi), tick
  restart/install OVER par bache. Jhootha tick kabhi nahi —
  signal bina tick nahi. Partial naam se: jo signal hook
  asal caller se na juda ho wo haath tick hi rahega.
- 2.4.1 checker kinare band: multi-jaanch throw par login
  fail-closed (teen mukhya raste; popup/cookie kinara
  partial naam se baki), recheckCaptcha/
  browse null-crash band sach line ke saath, LiveScreen token
  ek sach line, browser error asal wajah bole, screen-band
  stuck shabd sach, gho_/ghu_ sab prefix rok + test.
- Bache partial naam se: key khana launch screen (Command)
  par nahi Jarvis Home par hai, Live pehle se chale to nayi
  key greeting purane session se ja sakta hai, checklist me
  2.3.5 16 + 2.3.6 37 alag naam nahi (purani list naam se
  baki), STOP tick iraade par hai, R7 badi file aur kaatna, A3 token
  hub lane/Gemini awaaz stream/GCP setup, A4 canvas/blur
  phone-check, 14:04 battery garam/idle phone naap, 14:06
  support backend jawab app me, download hosting faisla user
  pending (public bina haan nahi).
- Phone proof baki naam se: key khana dikha, key dala Gemini
  boli, Achernar awaaz, message=awaaz, bola search nahi,
  bolte hue command, STOP ruka, checklist screen khuli, khud
  tick hua, haath tick, copy hisaab sahi + purani list
  (2.3.5 16 + 2.3.6 37 + baad ke naye) — delivered !=
  phone-verified.

## 2.4.1-PRO (vc191) — Bache kinare band, partial naam se (2026-12-20)
Delivered != phone-verified. Install OVER 2.4.0, kabhi uninstall nahi.
- Park supervisor shabd sach: park/stop par "kadam chal raha"
  nahi bolta; SACH_BLOCKER par blocker line. Poll blocking
  call ke baad stop jaanch — band ke baad status/message nahi.
- LiveScreen test/stream-list expire line bhi wahi sach-line
  (setup/expire/meta-padh-fail alag wajah; expiry=0 expire
  sach). Token value kabhi show/log nahi.
- R1 profile fail-closed dono taraf: multi-profile ho aur
  asal profile chaha na ho to login tab/lane/job bhi nahi
  chalega (default jar par chupke nahi), crash nahi sach
  line ke saath rukega. Guest multi-profile bina bhi
  kabhi nahi chalega; login multi na ho to ek hi jar
  hai — ek-login wahi se pakka. Phone proof baki.
- R7 aur kaatna: MainActivity 5504->5471 (thumbnail +
  accessibility jaanch alag file), MainRows faisle pure
  policy me behaviour test ke saath. Partial naam se: dono
  badi file (MainActivity/BrowserScreen) ab bhi badi hain.
- A3 partial sach naam se screen par: token phone ke
  surakshit store me hi (hub lane abhi nahi), chat jawab
  fallback awaaz se stream me, Gemini Live awaaz seedha
  stream me abhi nahi, GCP setup user ka.
- A4 race: bitmap ke baad dusra snapshot — beech me
  sensitive screen/consent band ho to frame phenka jata
  hai, bheja nahi. Consent wapas on par roko-line pal ka
  sach bolti hai. Partial naam se: dusri jaanch ke baad ka
  chhota pal, canvas/blur phone-check baki.
- 14:04 battery: screen par hai ya nahi asal lifecycle
  se, screen band par ticker antar 5 guna (battery
  bachat), Phone Health me asal battery % +
  memory naap sach line. Partial naam se: garam/heat aur
  idle kharch ka phone naap, verifier bache hisse phone
  proof baki. Confirm+STOP kayam.
- 14:06 support: purana saved secret load par jaanch ke
  saaf, naye key roop (GitHub/AWS/Slack/Bearer) bhi rok.
  Partial naam se: rok regex-soochi hai (naya roop choot
  sakta hai), backend jawab app me nahi (48 ghante ka
  vaada nahi), setup/update/Hinglish bache hisse baki.
- Swara simatna: LiveChat bolna bhi ek rasta AwaazTap240
  se; ginti 33 file/272 hit -> 32 file/265 hit. Partial
  naam se: VoiceManager/MainActivity me ab bhi bahut hai.
- Phone proof baki naam se: 2.3.5 ke 16 + 2.3.6 ke 37 +
  2.3.7 + 2.3.8 + 2.3.9 + 2.4.0 + 2.4.1 naye (supervisor
  shabd, poll stop, expire line, login profile fail rukna,
  dusra snapshot frame rok, battery naap line, purana
  support saaf) — delivered != phone-verified.

## 2.4.0-PRO (vc190) — Bache partial, sach partial naam se (2026-12-20)
Delivered != phone-verified. Install OVER 2.3.9, kabhi uninstall nahi.
Checker gate pehle FAIL hua (battery naam-matra, sach line
screen par nahi) — jad fix ke baad hi ye sach likha hai.
- R1 ek host: DWebView/WebView banane ki ek hi jagah
  (EkHost239 factory) — tab + headless dono yahi se.
  Partial naam se: login profile set fail ho to tab default
  jar par chalta rehta hai (sirf guest rukta hai) — us
  haal me ek-login pakka nahi. Phone proof baki.
- R7 kaatna behaviour test ke saath: BrowserScreen
  5105->4942, MainActivity 5634->5504; URL + GameLoop
  behaviour test. Partial naam se: dono file ab bhi badi,
  MainRows composable ka behaviour test nahi.
- A3 YouTube: liveChatId auto-resolve seema (6 koshish,
  20s gap) tak dobara try, retry sach line Live screen par
  dikhti hai; HTTP galti/token gaya par retry nahi, sach
  error. Partial naam se: token hub lane nahi (phone
  encrypted store, token kabhi show/log nahi), Gemini
  awaaz seedha stream me nahi, GCP setup user ka.
- A4 canvas+blur: privacy gate capture se PEHLE —
  sensitive snapshot par bitmap nahi banta, sensitive
  sach line ek baar boli jati hai (consent band par line
  aam taur nahi — switch tum khud band karte ho).
  Partial naam se: snapshot aur
  bitmap ke beech screen badal jaye to race bacha hai;
  blur/canvas phone-check baki.
- 14:04 battery: ticker gate asal kaam-haalat se (block
  Deferred pura hote hi ticker band; purani dead policy
  hati). Partial naam se: asal battery naap, memory/
  verifier/sach-status bache hisse phone proof baki.
  Confirm+STOP kayam.
- 14:06 support: password/OTP/key support text me ho to
  save/share rok. Partial naam se: rok regex-soochi hai
  (naya roop choot sakta hai), purana saved secret dobara
  nahi jaancha jata, backend jawab app me nahi (48 ghante
  ka vaada nahi), setup/update/Hinglish bache hisse baki.
- 14:08 fasna: park par sach line (captcha par sahi
  salah — khud solve karo; human/captcha par bache login
  raste nahi chalte, park line phir bhi aati hai).
  Retry/helper/alternative kram kayam.
- Swara simatna: PCM tap ek rasta AwaazTap240; ginti
  35 file/279 hit -> 33 file/272 hit. Partial naam se:
  VoiceManager/MainActivity me ab bhi bahut hai.
- Phone proof baki naam se: 2.3.5 ke 16 + 2.3.6 ke 37 +
  2.3.7 + 2.3.8 + 2.3.9 + 2.4.0 naye (ek host tab/login,
  chatId retry line screen par, blur capture-pehle,
  support rok, park/captcha sach line, tap awaaz) —
  delivered != phone-verified.

## 2.3.9-PRO (vc189) — Ek host, kaatna, sach status (2026-12-20)
Delivered != phone-verified. Install OVER 2.3.8, kabhi uninstall nahi.
- R1 ek browser host PARTIAL naam se: lane/terminal/HUD mini
  EkHost239 factory se, guest mini fail-closed (profile na lage
  to mini khulega hi nahi, login jar par kabhi nahi). Partial:
  DWebView seedha ab bhi BrowserScreen aur JarvisJobEngine par
  banta hai — "sirf factory" pura sach nahi, R1 partial hai.
- R7 kaatna PARTIAL naam se: BrowserScreen/MainActivity line
  ghati, host-state/persona alag file — behaviour test nahi,
  sirf file idhar-udhar hai.
- BrainTest alag section gaya, AI Brain ke andar mila (tab 30
  contract bhi saaf). Swara duplicate simatna PARTIAL naam se:
  sirf LiveChat ek fallback kram se gaya; Swara ab bhi 35 file /
  279 hit hai, simta nahi hai — jhooth tick nahi. Swara band ho
  to stream me awaaz nahi (system awaaz PCM tap me ja nahi sakti).
- A3 YouTube sach status Live screen par (token/lifecycle haal,
  token kabhi dikhaya nahi). Partial naam se: token hub lane
  nahi hai (phone encrypted store), Gemini awaaz seedha stream
  me nahi jati (Swara TTS bolta hai).
- A4 game canvas aankh frame-diff gate GameLoop me, frame na
  mile to act band (andha tap kabhi nahi); Live video privacy
  blur toggle (dhundla frame hi jayega, sensitive screen par
  frame pura roko, fail-closed). STOP par video consent wapas,
  capture band.
- A6 DELEGATE/UPDATE_PLAN/HIDDEN_DISPLAY_RUN handler asal caller
  ke saath, gate record AI Brain me dikhta hai. Risky
  (paisa/send/delete/public/live) DELEGATE par screen-tap
  ApprovalCard confirm; hidden steps me koi bhi act step
  (click/tap/type/js/extract/fill/upload/ajnabi — extract
  bhi act hai, engine uska code page par chalata hai) ho to
  shabd mile ya na mile screen-tap card HAMESHA, steps ka
  sach summary card par (js/extract par "page par code
  chalega" line, code khud kabhi nahi; type/fill value, URL
  token/userinfo kabhi nahi) — voice haan akela kabhi nahi.
  Goto URL me logout/confirm/pay/delete jaisa shabd ho to
  padhna-only par bhi card (goto GET kinara). Sirf
  padhna/goto (risky URL bina) hidden steps par card nahi,
  par sach line chat me jaati hai. wait_text/assert_text
  text JS-escape pakka (backslash+quote), injection band.
  Khaali steps [] sach Failed, 0-step Done nahi. Partial
  naam se: risky-URL shabd-soochi akeli pura bachav nahi,
  naya URL roop choot sakta hai; cardSaaf token-pattern
  soochi bhi partial naam se — naya token roop choot
  sakta hai (sk-/ghp_/Bearer/JWT/AIza mask hai). Hidden captcha/login
  par tab saamne khulta hai, user khud solve kare (auto-solve
  kabhi nahi); saamne na la paye to partial sach park. Partial
  naam se: DELEGATE budget loop-run se, hidden app-runner plan
  se juda nahi (browser steps wala rasta asal hai), risky
  shabd-soochi akeli suraksha nahi — downstream ApprovalCard
  bachav sirf DELEGATE ke liye sach hai, HIDDEN ke liye nahi
  (JarvisJobEngine me ApprovalCard nahi, isliye hidden act
  card pehle hi lagta hai).
- A7 API-key consent chetaavni + gate: onboarding, Brain
  settings, MainActivity settings (nayi/badli key consent bina
  save nahi, SHOW toggle hata — saved key kabhi nahi dikhti)
  aur SigninActivity (consent checkbox bina auto key fetch+save
  nahi, signin khud nahi rukta). Trained memory sach card +
  Dekho view + personal-detail HARD rok: password/OTP/PIN/
  key (AIza + sk- roop)/Aadhaar jaisa doc paste/file/link/
  PDF/image save/hub nahi, dobara dabane par bhi nahi —
  Home paste, doc-confirm fields, funnel title+text,
  hub-pull aur archive re-push par bhi wahi rok save/push
  se pehle (checker RE-GATE-3 M4-bacha2). Partial naam se:
  regex soochi akeli pura bachav nahi — naya likhne ka roop
  choot sakta hai; rok se pehle ke purane save doc is jaanch
  se dobara nahi guzarte.
- Battery/support sach line PARTIAL naam se: battery pollChale
  ka asal poll-gate caller nahi, sirf sach line hai — "idle
  fetch zero" is cycle ka naya saboot nahi, asal naap phone
  proof baki. Support backend jawab abhi nahi (48 ghante ka
  vaada nahi), backend baki naam se.
- Phone proof baki naam se: 2.3.5 ke 16 + 2.3.6 ke 37 + 2.3.7
  + 2.3.8 + 2.3.9 naye (ek host, BrainTest embed, blur toggle,
  canvas aankh, gate UI, consent, screen-tap card, captcha
  saamne) — delivered != phone-verified.
## 2.3.8-PRO (vc188) — Remove sach + fasna fix (2026-12-20)
Delivered != phone-verified. Install OVER 2.3.7, kabhi uninstall nahi.
- L1 R5: purana popup caller/comment grep 0; login gate naya
  kram — human_required par alternative (login atke par guest)
  bacha ho to pehle wahi chalega, full-screen signin sirf
  jab koi rasta na bache, captcha par signin screen kabhi
  nahi (visible solve). R4 mock/demo check: user ko demo/
  mock asal jaisa kabhi nahi (ShareSurface/BrainTest sach
  line kayam). R6 VirtualDisplaySpike -> VirtualDisplayProbe
  naam, asal caller kayam.
- L2 R2 ek fallback kram: Live Achernar primary, phir Swara,
  phir system awaaz; sab fail to wajah wali line chat me
  (chup kabhi nahi). R3 BrainTest preview ek browser tab
  sach line user ko dikhti hai. Partial naam se: BrainTest
  alag screen merge nahi hua, Swara 33-file duplicate poora
  simatna baki.
- L3: memory export share chooser se (key/password/OTP
  kabhi nahi), support app ke andar save+share (jawab app
  me aane ka system abhi nahi — sach line), confirm har
  sensitive kaam screen tap se hi (voice haan akela nahi),
  STOP sab cancel, idle poll/fetch zero gate ticker par,
  first-run Hinglish pehle line, update par data bacha
  rahega line kayam, verifier caller kayam. Partial:
  battery/heat phone saboot baki, support backend jawab
  baki.
- L4: WAITING park se pehle retry/helper/alternative kram
  policy + asal caller BrainAdapter me; caller-0 = tick
  nahi probe gate har naye symbol par.
- Checker-fix: generic "(password/OTP/captcha tum khud)"
  template asal captcha nahi (video login signin khulega,
  asal captcha phrase par hi visible-solve line); login
  human ke baad guest alternative fail ho to dusra login
  kabhi nahi (guest hi, phir signin ek baar); parallel
  tukdo me OPEN_SIGNIN/CAPTCHA ke baad bhi dusra login
  kabhi nahi (shared flag teeno faislo par); park line
  sirf asal park par. Asal-wajah test jode.
- Partial naam se baki: R1 ek browser host simatna, R7
  MainActivity/BrowserScreen kaatna, A3 YouTube token hub/
  awaaz stream, A4 game canvas aankh, Live video privacy
  blur, download hosting faisla user pending (public kuch
  nahi).

## 2.3.7-PRO (vc187) — Caller-dead zinda: GameLoop/video/broadcast/EkStrip/upkeep (2026-12-20)
Delivered != phone-verified. Install OVER 2.3.6, kabhi uninstall nahi.
- L2 GameLoop asal caller: do_task PHONE game branch se runner
  (capture->vision decide ek-line->paisa hit-label gate->tap/swipe/
  multi/joystick->frame-diff verify), STOP bandKaro har STOP jagah
  + ek-tap, ek samay ek loop. sendVideoFrame pump asal: LiveScreen
  consent Switch PRIVACY_SACH ke saath, consent bina frame kabhi
  nahi, wapas lene/Live band par turant band, 1fps+frame-badla+
  payment/password sensitive gate, frame save/log kabhi nahi.
  Checker-fix (B3/M1/M8): snapshot na mile to game tap/frame
  fail-closed band (sensitive mano); video capture session+
  rate jaanch ke baad hi, max 1 capture/sec, capture-fail bhi
  3-fail band + sach line. Partial: chat-se game goal purana
  loop (runner Live branch me); reflex/FPS seema (turn-based);
  chalta gesture cancel Android seema; canvas hit-label
  kamzor; video fail-band par switch stale ON reh sakta hai
  (off/on se phir shuru).
- L1 Broadcast transition asal caller: RTMP judte hi streamStatus
  poll -> active par transition live; STOP par local turant band
  + background complete (privacy-pause par complete kabhi nahi);
  stream key safal bind ke baad hi store, kabhi show/log nahi;
  liveChatId auto fallback, silent re-auth caller, streamList
  (key jawab me nahi), token setup Hinglish guide+test button
  kayam. Checker-fix B1: chat->Gemini bridge HATAYA — viewer
  chat text tool-wale Live session me user role se kabhi nahi
  jayega (public prompt-injection se tool/paisa gate tod
  sakta tha); chat jawab sirf LLM+Swara (tool-bina rasta).
  Broadcast session generation guard (purana outcome naye
  session par nahi).
  Partial: GCP setup/verification/quota user+phone; thumbnail/
  scheduled, backup ingest, stereo; process mare to complete
  nahi jayega.
- L3 EkStrip asal route: navigate/controls decision BrowserScreen
  + OwnLane me wire (lane load/controls borrowed lane par, user
  tab nahi badalta), ek strip chip-row, close/evict/persist
  guard, ek login session, guest alag, profile-fail sach UI,
  renderer-crash wahi profile. Checker-fix B2: guest profile
  fail = hidden tab/lane/job teeno roke (AI Mode login/default
  jar par kabhi nahi; bahari default tab par guest job fail;
  zinda hidden tab guest-profile pakka ho tabhi reuse).
  EkStrip control pauseAutomation asal (user control par
  automation STOP + sach), automationRunning job/lane samet,
  find lane par bypass band, OwnLane crash 5-min window,
  popup child navigate guard. Partial: top lane Row kayam
  (pehli baar lane khulne ke liye) + strip chip dono,
  closeTab TaskTab internal guard nahi, borrowed crash
  body-host chip dobara tap, lane navigate par URL bar user
  tab ka dikha sakta hai, HUD mini bitmap, Projects preview.
- L4 Engine kaatna pehla tukda EngineUpkeep237: upkeep runner
  asal caller (kaam-khatm + app-khulna, din ek baar, network 0,
  delete nahi), BLOCKED_USER_ACTION producer + BLOCKED run
  report asal caller, MemoryMap fact/citation/provenance caller,
  tool schema/deferred planner call-site, ApprovalCard gate
  record hash-only. Checker-fix: BLOCKED purana-plan guard
  (goal+samay match bina BLOCKED nahi, asal park producer
  likhta hai), upkeep+gate ek lock, memory fact delete +
  sab-bhool-jao me fact bhi. Partial: engine poora kaatna
  baki, BrainSettingsCard gate record UI baki,
  DELEGATE/UPDATE_PLAN/HIDDEN_DISPLAY_RUN handler nahi,
  REFLEX_SACH/strokesJson/make_call SL-5 naam se kayam.
- Phone proof naam se baki (delivered != phone-verified):
  game loop asal khel + STOP turant, video consent on/off,
  broadcast live/complete asal, chat LLM+Swara jawab, ek strip
  controls sahi tab, guest crash/profile-fail rukna, video
  capture band Live-band par, upkeep report, BLOCKED
  history + purane 2.3.5 16 + 2.3.6 37 check.

## 2.3.6-PRO (vc186) — Partial pura: YouTube token, multi-touch, ek strip (2026-12-20)
Delivered != phone-verified. Install OVER 2.3.5, kabhi uninstall nahi.
- CI fix (PR137 pehla CI fail, 6 compile error): BrowserScreen
  profile param asal lagta hai (aam tab login, hidden-backend
  guest — pehle param ignore hokar guest bhi login banta tha);
  LiveScreen message declare YouTube connect se pehle.
- L1 YouTube: Authorization API on-device token (secret hardcode nahi,
  encrypted store, token/key log/show kabhi nahi), GCP setup card
  Hinglish kadam + SHA-1 copy + test button, liveChatId auto
  (active/upcoming, manual fallback), broadcast confirm-gate
  (Unlisted default, autoStart band, AI disclosure), Gemini Live
  awaaz PCM tap stream me. User kadam: GCP API enable + Android
  OAuth client + test user (setup card me kadam). Phone-proof baki:
  setup sach, connect, chatId auto, chat padha/likha, broadcast,
  do gate, Gemini awaaz echo, STOP complete, token expire, disconnect.
- L2 Game: multi-touch multi-stroke, scripted+reactive joystick
  (continueStroke; reactive chain live+decision joystick ka asal
  rasta, checker F3 fix), frame-diff verify (dobara tap nahi),
  GameLoop policy/class alag budget/STOP, Live sendVideoFrame
  (1fps policy, consent/sensitive gate), swipe sensitive chhed
  band, reflex sach. Partial sach naam se: GameLoop caller nahi
  hai — poora capture-decide-act loop kahin se nahi chalta, game
  kaam aam autonomous loop se hota hai (decide route jod baki);
  sendVideoFrame caller nahi hai — video pump consent UI/caller
  baki; reflex/FPS design seema.
- L3 Ek browser: EkStrip236 policy (lane close/evict/persist mana,
  guest alag), borrow/return body-host wahi screen (fallback
  full-screen sach), popup parent host, cookie login jar, hidden-
  backend guest, JobEngine login profile, HUD mini guest+sach,
  Terminal login profile NAHI (suraksha-faisla). Partial: HUD mini
  asal bitmap, automation-user takraav pura niyam, Projects preview,
  lane renderer-crash recovery, strip chip-row visual merge,
  controls lane-route UI, profile-fail sach line UI. EkStrip policy
  (rulesFor/navigateAllowed/controlAllowed) abhi test-only hai —
  navigate/controls route wire partial, lane band na hona chip row
  me close button na hone se hai. Broadcast taiyaar hota hai, LIVE
  YouTube Studio se — transition caller partial, UI sach bolta hai.
  MemoryMap FactRecord/citationLine + REFLEX_SACH caller partial,
  strokesJson dead field (text hi asal hai).
- L4 Muse: ApprovalGate consume-once + ApprovalCard asal host
  MainActivity root me (checker F1 fix: pending ho ya na ho,
  confirmed=true akela kabhi nahi — card banta hai, kaam rukta
  hai, screen tap approve safal ho tabhi bandha kaam ek baar;
  expired approval kabhi approve nahi, F5). Decision MULTI_TAP/
  JOYSTICK/SWIPE hit-label+payment-prompt sensitive gate (F2,
  paisa button confirm bina nahi). MemoryMap registry Memory
  screen par naksha section me asal dikhta hai (F4), automation
  run start RUNNING/finish terminal record asal wire + history
  line Automation screen par. Tool argSpecs+deferred select,
  upkeep din-ek-baar network nahi. Partial sach naam se: engine
  kaatna (move-only surakshit nahi is cycle), upkeep runner
  caller nahi, BLOCKED_USER_ACTION producer nahi (enum+resume
  line ready; login-ruka BLOCKED_NO_SESSION se record hota hai),
  ContextKeeper provenance likhna baki.

## 2.3.5-PRO (vc185) — Zinda saathi: Live bole, haath chalaye (2026-12-20)
- Root fix (phone log 11:00/11:02/11:03): video gate Flow ka (Flow pakka to video chalega, Brain Test human par 1-minute jhooth band, sach line); file jawab page-chrome saaf + baseline purana jawab naya nahi (Skip to main content kachra band); shown=spoken — Live transcript bina audio aaye to wahi line Swara bole, sach line chat+awaaz dono, terminal speak ek dobara koshish; baat routing — baat/about/aaj-abhi browser search nahi, reply SDK guest lane, live research sirf asal taaza par AI Mode guest, browser sirf image/video/live/asal kaam.
Intent: ek shareer — Live munh, tap haath, game/audience/
login sab usi ek browser shareer se. Delivered != phone-
verified. Install OVER 2.3.4, kabhi uninstall nahi.
- LOGIN P0: SIGNIN_PROBE diagnostic (host+flags+UA+profile,
  credential kabhi nahi); container owner/host alag (orphan
  jad band, Main onResume reattach); load se pehle signin UA,
  popup child puri setup (signin UA+profile cookies); probe
  visible() filter, ChatGPT avatar+composer pakka, click
  kram Continue-with-Google pehle; per-provider persisted
  state, loggedIn=Gemini pakka, teeno sach alag; API key
  Gemini pakka hote hi, terms lane saamne dikhe.
- LIVE HAATH: open_app/tap_screen/swipe_screen/screen_dekho/
  press_back asal phone action; do_task phone kaam asal
  phone loop (browser-chat jhooth band), result turant
  (INTERRUPT), STOP asal cancel (HUD+voice, Live job bhi).
  Game-mode canvas tap khula (safety gate kayam: paisa/
  delete confirm), SWIPE schema+prompt+dispatch, swipe
  bounds+STOP. Sach seema: turn-based/slow game chalega,
  reflex game cloud loop se nahi — vaada nahi.
- YOUTUBE: chat endpoint liveChat/messages + maxResults
  200 + pollingInterval + pageToken; jawab link/phone roko;
  voice/agent live trigger confirm DIALOG se (voice haan
  akela nahi), STOP voice bina confirm; stream key secret
  kabhi log/show nahi. Chat token OAuth abhi bhi setup
  baki (partial naam se) — chat padhna token ke baad.
- EK BROWSER: Browser tab ke sab tab login profile par
  (session ek jagah), provider lane usi shareer ke naam
  wale tab, browser-test popup alag WebView nahi ek browser
  ke tab me. Partial: lane container/Browser strip alag
  host, JobEngine/mini/Terminal alag — merge agla cycle.
- MUSE PATTERN (Audit D P1-P5): TaskWindow bandhan
  (continue wahi window, hijack band), StatusBus ek sach,
  Brief sources/kya-nahi/report-format lazmi + checker
  typed saboot, DeliveryGate, raasta-badal table.
  2.3.6 partial: MemoryMap, tool schema, ApprovalCard,
  engine kaatna, run-history, upkeep halka.
- Hard kayam: paise/delete confirm, password/OTP save
  nahi, captcha visible, mic khud nahi, idle fetch 0,
  live se pehle confirm dialog.

## 2.3.4-PRO (vc184) — CEO cycle partials (2026-12-20)
Watchdog cycle: 2.3.3 ke partial naam se pure. Delivered !=
phone-verified. Install OVER 2.3.3, kabhi uninstall nahi.
- HUD haath-draw: touch strokes canvas par, stroke/point
  sach hisaab title me, Clear button; draw-box hamesha.
- generate_media local image file seedha HUD bitmap
  (file na mile to sach line, mock kabhi nahi).
- Browser lane chips alag: Tumhara/Jarvis/Flow/ChatGPT/
  Guest, sach target+login label (jhootha Connected nahi).
- Popup pehla target message kram se (file vs URL jo
  pehle aaya wahi khule).
- HubWs ping 60s asal OkHttp pingInterval + app PING;
  keepalive fetch nahi, idle fetch 0 sach line.
- Subagent team parallel asal: supervisorScope, cap 3
  batch, ek cancel/fail baki zinda, sach status har
  worker par; fan_out bhi waisa hi.
- Bina-signal stuck 20s: pehla signal na aaye to 20s
  par helper/retry (60s cold gap band, cap 2).
Partial naam se: video HUD bitmap nahi, content:// image
pick nahi, haath strokes save nahi, popup website tap par
khulta hai, BrainAdapter tukda-baant prod caller baki,
download/hosting user faisla.

## 2.3.3-PRO (vc183) — CEO plan agla release (2026-12-20)
Watchdog cycle: 2.3.2 ke baad ka plan. Delivered !=
phone-verified. Install OVER 2.3.2, kabhi uninstall nahi.
- HUD draw: Live draw_on_hud tool -> HUD canvas asal
  drawing (line/circle/rect/text, coords 0-1000, galat
  command sach count ke saath chhode, cap 200), title sach
  line, "Drawing saaf karo" button.
- Image HUD: show_on_hud image url -> mini-screen me asal
  bitmap (8MB cap), Save MediaStore Pictures/Jarvis sach
  result line (jhootha success nahi).
- Live transcript HUD par bade akshar shabd-shabd, turn
  khatm par saaf; Brain partial bhi wahi line.
- Browser lane switcher (Tumhara/Jarvis lane/Guest) sach
  session label; khula page HUD mini-screen par; mini
  "Full screen" wahi lane khole, aam site par jhootha
  lane nahi. Popup asal kaam par: Command chat result me
  link/file -> "Popup me dikhao" (image/video/website/
  file, Download/Save sach line).
- Long-task tukda checkpoint/resume (partial catch par,
  max 3 tukde, har tukde sach status, merge dohra nahi).
- Stuck: signal ke baad 20s khamoshi = attempt beech-rok
  + helper salah + dusra rasta (bina-signal 60s cold lane
  saboot, cap 2, phir sach blocker).
- Parallel baant: tukde alag job, ek fail/cancel baki
  zinda, checker jod partial naam se; bhaari kaam queue
  kram se (RAM/heat sach), halka asal parallel.
- Idle fetch 0: Browser stall-watchdog page load ke baad
  band; HubWs ping 60s keepalive sach hisaab (fetch nahi).
- Partial naam se: HUD haath-draw+padhe, generate_media
  local file seedha HUD bitmap, Flow/ChatGPT alag chip,
  subagent team engine parallel jod, bina-signal stuck
  20s — agla release. Download/hosting user faisla
  pending, public kuch nahi.
- Tests: HudDraw233 8 + BrowserLane233 9 + Cycle233 14
  (local probe 31/31).
- Phone-only: draw canvas dikhe, image save gallery me,
  transcript bade akshar, lane chip/session sach, popup
  asal result par, lamba tukda resume, stuck rok line,
  idle poll band.

## 2.3.2-PRO (vc182) — Pura-audit fix (2026-12-20)
Pura app audit A/B/C/D ke P0/P1 gap band. Delivered !=
phone-verified. Install OVER 2.3.1, kabhi uninstall nahi.
- A-P0: ShareSurface nakli demo cards hate (chart asal
  automation runs, approval asal share item par); Creator
  mini-view asal state + asal STOP/chalaye (label-only band);
  popup save saver-result sach line (jhootha success band);
  VoiceResearch token link nahi — access-code sach (hosting
  faisla user pending, public kuch nahi); section history
  cap per-section 80 (global 80 se purani baat marti thi).
- B-P1: API key plaintext -> encrypted vault (migration +
  plaintext saaf); own-lane captcha full-screen saamne,
  solve par wahi kaam ek baar dobara; Live net-check
  voicePath asal gate (net na ho pehle Swara sach line);
  search-answer AI Mode guest fix (scrape rasta band,
  FixedRouting enforce); key-create dialog kadam loop
  (project/new-project allowlist, shartein user ki).
- C: playbook EXECUTE_SKILL jhoothi safalta band — armed =
  kaam baki ok=false, puri instructions planner ko, dobara
  armed loop fail. Download/hosting user faisla pending —
  carried-forward, public kuch nahi.
- D: gate asal button label padhe (TAP_NODE/TAP_XY),
  carve-out "paid" ab "pay now" nahi dabata, gate direct
  tests, CI vc-floor 181, signing debug fallback band
  (keystore na mile release fail-loud).
- Live voice (user jod 07:37): 30 awaaz select Settings me
  (Charon/Fenrir/Orus/Puck/Kore/Sulafat/Gacrux aage;
  default Achernar, user faisla 07:45), setup
  speechConfig me asal; bolte hue function-calling command
  (NON_BLOCKING); system instruction trained (Hinglish,
  bhai, chhota jawab, kaam par command, paise/OTP par ruke).
- CEO 07:57 fit hissa: Live show_on_hud (HUD+chat likha/
  image-link) + open_browser_fullscreen (alag lane full-
  screen show-only). Baki (HUD asal draw canvas, browser
  HUD-popup, bina-ruke long-step chain) CEO plan agla
  release — scope gate nahi toda.
- CEO plan 2.3.2 fit: Phase 0 pura; checkpoint har attempt
  disk par + restart adhura-kaam card; supervisor 60s
  khamoshi par atka attempt cancel, agla rasta; HUD panel
  scroll + drag bounds; idle 700ms poll band (StateFlow).
  Baki Phase 1-5 pura 2.4.0 (CEO_PLAN_2026-12-20).
- SDK (user order 08:00): Brain Test me asal test button
  (guest lane asal jawab+samay), parallel chat purana sach
  band (overwrite band), sachLine wire, AAR version note
  app/libs/GEMINIBRAINSDK_NOTE.md. Jo SDK nahi kar sakta
  (image/video/live/file/signin) sach partial — browser
  lane se hota hai. Guest cookie phone-proof baki.
- Bug 08:22: key hai phir Gemini bolti kahan — jad Live
  toggle gate me chat provider tha. Ab gate sirf mic+key,
  ek hi saved key (vault) Live bolegi, Save readback verify
  sach line ke saath.
- Order 08:24: jo chala hai wahi Brain — Live instruction
  me pura kaam, jarurat par solution khud, dusra rasta,
  aadha nahi; rukna sirf paisa/OTP/captcha/confirm.
- Tests: PuraAudit232Test 20 (local probe 20/20).
- Phone-only: captcha saamne solve+retry, key vault
  migration, Live awaaz asal badle, net-band Swara line,
  AI Mode search jawab, key dialog kadam, section purani
  baat, popup save sach, Creator Stop asal.

## 2.3.1-PRO (vc181) — Miss-fix pura (2026-12-19)
User order 22:28 IST: bahut kuch miss, fully functional nahi,
audit test check karke pura karo. Audit A/B/C P0/P1/P2.
Delivered != phone-verified. Install OVER, kabhi uninstall nahi.
- P0: Live default ek stop se marta nahi (session != default);
  HUD status clear/update asal; media text bina finish, blob
  download, login-profile cookie, purani media result nahi;
  bad_request image/video/live ko chat nahi banata; fix-lane
  retry asal; guest-file bina-upload Success band (file login
  lane ya sach blocker).
- P1: Live confirm confirmed=true se pura, tool cancel asal,
  do_task Executor; signin container wapas lage, purani key
  verify karke sach line; SDK captcha hide+dobara-ask, section
  newChat asal flow se, model work/deep se, STOP asal cancel;
  mode-strict fix lane khaali nahi, choice sach line dikhe,
  live fallback chup switch band; supervisor solution kram
  execute + fasa pehchan progress se; popup image/video/
  website asal preview; settings/profiles asal lagu; memory
  dedup + kaam-anusar pattern.
- P2: Live error wajah alag (key/project/quota), free-tier line,
  120s khamoshi band, section context; chat partial live
  likhe, transcript jod ke; watcher password/captcha par
  click nahi, Turnstile pehchan; helper salah action se,
  duplicate resend band; fast samay naap report me.
- Phone-only: asal signin/key, Live echo, SDK cookie, captcha
  dobara-ask, media download, popup player. Hub download
  2.0.4 hosting faisla user pending — carried-forward.

## 2.3.0-PRO (vc180) — Bada order pura (2026-12-19)
Delivered != phone-verified. Install OVER, kabhi uninstall nahi.
- Live DEFAULT: Gemini 4 Live (apni key) mic tap par pehle,
  Gemini 4 Translate alag mode; samajh ke Hinglish bole,
  command tools se Executor/browser kaam (NON_BLOCKING).
  Mic khud kabhi nahi; Swara fallback wajah ke saath, chup
  kabhi nahi. Transcription shown=spoken, resumption+
  compression, AEC (VOICE_COMMUNICATION), affective/camera
  lagatar default OFF.
- Routing pakki: image=Gemini, video=Flow, live research=
  AI Mode guest fix (explicit choice se upar, retry usi lane,
  chhupa switch nahi). Search-result sirf image/video/live.
- Signin theek: kaam wale browser (login profile) full-screen,
  user khud login, one tap teeno watcher (Flow labs.google
  jad fix, 2-sanket pakka, 3/3 par hi mark+key). Purana HUD
  popup/credential-fill/dusra button PURA remove.
- GeminiBrainSDK v1.0.0 guest text lane: default
  gemini-3.6-flash, streaming partial turant, fail par khud
  fallback, captcha visible showBrowser. Signin/media/live
  SDK me hai hi nahi — browser lanes ka kaam. Permission nayi 0.
- Supervisor: kaam chalte har second check/status screen par,
  fasa pehchan+solution kram; idle fetch 0 kayam.
- Soch-samajh ke pura: fail par alternative/helper, sawal
  sirf zaruri, sensitive confirm+STOP gate band nahi.

## 2.2.0-PRO (vc179) — SDK hatao, khud ka system (2026-12-17)
User order 13:51 IST: SDK pura nikalo, kaam nahi kar raha.
Delivered != phone-verified.
- Automation Brain SDK AAR pura hata (gradle/proguard/reflection
  sab); DEX me com.raj.alagbrain 0 hona chahiye.
- Jarvis ka khud ka system: apni WebView lanes (login profile
  ek, guest alag) — Gemini + AI Mode + ChatGPT + Flow, sara
  kuch jaisa SDK me tha (chat/image/video/file/decide/library/
  section/flowSettings/selfHelp/command/control/profiles).
- Ek baar signin -> Sign in with Google se teeno trigger+verify;
  login baad API key khud create karke set (verify karke hi);
  tab tak AI Mode guest. Password/OTP save kabhi nahi, captcha
  visible hi.
- Fast turant fetch (13:52): MutationObserver push + 250ms poll
  fallback, partial live, sthir jawab turant result; idle 0.
- Fetch samjhe+access (13:53): jawab+media+link/source structured,
  lastFetch Jarvis ke paas.
- Brain Test asal browser apni lane se. Nayi permission 0.

## 2.1.3-PRO (vc178) — Skydive-pattern P0 G1-G6 (2026-12-17)
Pattern samjha, code/asset/UI copy nahi. Delivered != phone-verified.
- G1 tap cursor/ghera: har tap/long-press se pehle target par
  ghera+ripple (Aam 300ms, Savdhaan 700ms, Tez 180ms),
  FLAG_NOT_TOUCHABLE; sensitive screen (OTP/PIN/password) par
  ghera nahi.
- G2 annotation note: tap target par "ye wala" note, 5s me
  khud hate, tap se hate, screen block nahi.
- G3 instant STOP: circle haalat me bhi STOP pill; StopSignal
  gesture/type se pehle check; stop summary (ho chuka/nahi
  hua) + takeover-resume "wahi se aage karun?" / "wahi se
  aage karo" bolne par wahi goal dobara.
- G4 Live sach-line: 6 tool naam, awaaz Google, free-tier
  data-use, 9-min cap — spoken + Settings dono. Purani
  "koi action nahi hoga" hati.
- G5 no-store session: bol/Settings toggle; chat persist
  nahi, OCR hub nahi, log sirf ginati; band par saboot line;
  retention ginati Settings me. Seema: chat screen par
  dikhegi (memory me), disk par save nahi hogi.
- G6 Savdhaan/Aam/Tez: bol+Settings; Savdhaan har outward
  step confirm; Tez pacing kam (120ms floor); sensitive
  (money/send/delete/security) confirm kisi mode/pref se
  band NAHI — purana pref-OFF bypass hata (gate+replay).
- Nayi permission 0. Mic khud nahi khulta, idle fetch 0,
  paisa/PIN/OTP user ke haath, captcha visible only.

## 2.1.2-PRO (vc177) — Baki-gap pura (2026-12-17 order)
User: "pura kaam ho gaya? kuch baki hai to karo pura."
Kasauti cross-check 2026-12-16 (191 item). Code se pura
hone wale gap:
- Captcha auto-solve rasta PURA hata diya (opt-in bhi nahi,
  client/policy/log/card/pref delete, purana pref saaf).
  Captcha visible card/HUD me user khud solve karega,
  session yaad rahega. Silent auto-solve kabhi nahi.
- Ek-kaam cancel (D182): queue registry (id/label/haalat),
  khada kaam cancel, chalta kaam roko Brain Test button +
  bol kar "brain kaam roko". Sach seema: SDK me per-job
  cancel nahi, killAll hi hai — chalta kaam rokne par
  saari Brain lane band hongi, ye pehle saaf likha/bola.
- Bade-akshar bujurg mode (D164): Settings toggle turant
  laagu, poori UI akshar 1.35x, bol kar "bade akshar karo"
  bhi. Type zaruri nahi.
- Quota/restrict (D173): pehchan code+wajah se, saaf line
  + dusra rasta (API key / wait / dusra account), restrict
  par 24h cooldown, baar-baar try nahi.
- Skills ginati sach (D77/D78): catalogue 84, attribution
  cat-flow-video/cat-social-post jud gaya, 53 deterministic
  + 31 playbook. Ginati daava hai, phone-proof nahi.
- Silent-fail: Brain Test send exception par wajah+basy
  band, dedupe cancel par wajah, SDK padhai fail par
  diagnostic — chuppi nahi.
- Subagent asal tool: Checker deterministic verdict (LLM
  bina), Cafe services+case asal, Automation run-history
  asal. Builder plan-gate seema imaandaar.
- Baki daava nahi: phone-proof checks 49-65+, SDK source/
  licence author-side, APK download hosting faisla user,
  asal signin/payment phone par hi sabit hoga.
- Delivered != phone-verified. Install OVER old.

## 2.1.1-PRO (vc176) — Signin/fetch/queue jad fix (2026-12-16 22:27 report)
User: signin teeno me nahi hota, signin wala browser alag lagta
hai; fetch bina matlab; queue bina matlab. Jad saboot ke saath:
- Signin EK browser: HUD signin ab SDK ki asal login lanes me
  (Gemini|login pehle Google pakka, phir Flow|login,
  ChatGPT|login har ek apni lane me verify), lane destroy kabhi
  nahi, profile naam diagnostic me. Pehle throwaway alag
  WebView banta tha (attach bhi nahi) — session lane tak
  pahuncha hi nahi. Lane na mile to visible login sach, alag
  browser kabhi nahi. Preview front login lane pehle (purani
  guest page wala bhram band). Password/OTP save kabhi nahi,
  captcha visible hi.
- Fetch sirf matlab ka: Brain Test idle loop band (per-second
  tick sirf kaam/signin chalte hue, idle fetch=0), section
  khulte hi lane garam/fetch band, kaam khatm par aakhri state
  ek baar phir chup.
- Queue sirf matlab ka: queue sirf bhaari kaam (image/video/
  file/website/code/longterm/research); chat/decide/live/
  details turant, queue me nahi. File-kaam dedupe (wahi kaam
  ek hi item), position saaf ek line, purana pending kaam
  (30 min se purana) login par bina bole nahi chalega.
- SDK AAR v0.4.7 waisa hi (app parat fix, guide badlav nahi).
- Delivered != phone-verified. Install OVER old.

## 2.1.0-PRO (vc175) — Pura audit FIX (2026-12-16 20:08-20:15 orders)
Audit F-01..F-30 + SDK/skills + automation/security. Dono
skills pura, jad pehle TDD.
- Drawer section 28 Subagent Team khulega; UiContracts 0-30.
- BrainSdk rotation par nayi Activity se re-init, init-fail
  diagnostic; queue nested deadlock jad fix + atomic cap;
  reply catch status-shabd wala asal jawab bhi pakde.
- Website/SDK project: SDK lane multi-file bundle (code/file/
  SQL) fetch/parse+continuation, project manifest/import,
  READ_PROJECT/LIST_PROJECTS/PATCH_PROJECT_FILE, preview
  console-error pakad, plan phrase badi, repair-jaal band,
  backend api.md + server.js bug fix, .env/size/hidden seema.
  "SDK se seedha website banao" bundle lane chalata hai.
- Browser: select/check/click_selector/scroll/download agent
  bhasha me; ruke to screenshot+info "ye kar raha hun, yahan
  ab kya karun"; step-confirm mode (goal phrase ya pref) har
  step pehle puche, sab-allow bhi.
- Popup samajh ke band: JS alert padh-log, confirm surakshit
  Yes/khatarnak No+ask, prompt cancel+ask, DOM modal/cookie
  Reject pehle, popup tab close, permission deny log. SDK
  lane andar popup AAR me hai (source nahi) — app parat policy.
- Silent fail: Brain/browser/website lane diagnostic log.
- Captcha silent auto-solve kabhi nahi; opt-in default-off,
  dikhta hua hi, agent park. Password/OTP save nahi, money
  user, delete confirm bina nahi.
- Delivered != phone-verified. Install OVER old.


## 2.0.9-PRO (vc174) — Startup crash jad fix + signin teeno + reply catch + kaam queue (2026-12-16)
Report 10:48 IST "Jarvis khulte hi band ho jata hai crash",
jod 10:52 (signin teeno, reply catch, queue) + 10:53 (har
workflow verify). Skills dono pura (superpowers systematic-
debugging/TDD/verification + gstack qa/review/ship).
- **Startup crash jad:** Brain Test (30) saved tab hone par app
  khulte hi wahi section restore hota tha — SDK browser
  container reparent + lane garam startup ke pehle pal me,
  crash loop. Ab section 30 startup par kabhi restore nahi
  (Command khulta hai, Brain Test drawer se khud kholo);
  Brain init pehle paint ke baad guarded; Brain Test har-second
  loop + preview factory state-write guard. App khulna Brain
  ki gadbadi se kabhi nahi rukega.
- **Signin teeno pura sahi kram:** jad — HUD signin default
  profile me hota tha, SDK login lane "login" profile me hai,
  session wahan pahuncha hi nahi; guest textarea ko signin
  samajh kar ruk jata tha; SDK logged_in flag kabhi mark nahi
  hua. Ab: Gmail password popup ke baad PEHLE Google signin
  pakka (login profile, account-button pehchan, field khaali
  ho to dobara bharo), phir teeno Gemini→Flow→ChatGPT kram
  se trigger (Sign in/Continue with Google + account chooser
  user wala), pakka verify par hi logged_in mark. Password/
  OTP one-time save kabhi nahi, OTP HUD me, captcha visible.
- **Reply catch:** jad — partial (browser par dikha reply)
  adapter bhool jata tha, timeout/error/khaali final par pura
  jawab gir jata tha. Ab aakhri partial yaad rehta hai, pakka
  jawab-jaisa partial timeout/error/khaali par catch hokar
  result banta hai; status-filler jawab nahi banta.
- **Kaam queue:** bhaari Brain kaam ek samay EK, baaki FIFO
  queue me kram se (position status me dikhta hai, cap 20 par
  saaf mana) — RAM kam, phone garam nahi, zyada kaam ek saath
  aaye to kram se chale, koi gira nahi.
- **Workflow verify:** crash/startup, signin teeno, catch,
  queue, Brain Test, chat/image/video/file, auto provider —
  unit mock + emulator asal launch (saved Brain Test tab ke
  saath bhi) + SDK emulator test.
- Delivered != phone-verified. Install OVER old, uninstall
  kabhi nahi.

## 2.0.8-PRO (vc173) — Brain Test section (2026-12-16)
User order 06:46 + jod 06:48 IST. Skills dono pura (superpowers
writing-plans/TDD/verification + gstack review/qa/ship).
- **Alag "Brain Test" section (30):** RESULT upar, signin +
  teeno status (Gemini/Flow/ChatGPT alag-alag line, har second
  live refresh) wahi section me, simple chat khana +
  image/file/document/audio/video upload (20MB/file cap) + Send,
  NICHE SDK background browser ka LIVE preview, report list
  (aakhri 30, copy/export, Logs me BRAIN_TEST_RESULT).
- **Preview me ASAL BROWSER (07:07 order):** SDK AAR public API
  me WebView exposure nahi hai, par BrainEngine ka container
  FrameLayout (decor ke peeche, saari lane WebView usi me) javap
  saboot se mila; proguard keep rule se naam bachte hain.
  BrainPreviewBridge wahi asal container Brain Test preview me
  reparent karta hai, chosen lane front, section band hone par
  decor ke peeche wapas. Screenshot/mock nahi; tap SDK ne band
  rakha hai taaki automation na bigde. Section khulte hi khaali
  haalat me Gemini lane garam (sirf page, quota nahi).
- **Auto provider Brain Test me bhi:** send hamesha AUTO/AUTO
  (settings strict choice yahan lagu nahi) — login/guest haalat
  dekh ke jo chal sakta hai wahi khud chune (bina login
  guest-only, file AI Mode guest pehle, video Flow login),
  chosen provider/mode live status/preview me dikhe
  (BrainAdapter.onAttempt), fail par 1-minute try window ke
  andar agla feasible rasta.
- **1 minute try phir FAILED report:** Brain Test send ka kul
  try budget 60s; fail/window-khatm par FAILED mark + report
  entry persist (samay/kind/provider/mode/try/elapsed/wajah,
  prompt preview redacted). Thandi guest lane 60s se dheemi ho
  sakti hai — Brain Test me failed report hoga, aam chat ka
  budget waisa hi bada hai.
- **Signin wahi section me:** HUD popup ek-baar signin teeno
  automatic (existing flow reuse, password/OTP SAVE KABHI NAHI,
  OTP HUD me, captcha visible hi) + visible login dusra rasta;
  verify hue naam persist (credential nahi), teeno status live.
- Media result gallery save (Pictures/Jarvis, Movies/Jarvis).
- Delivered != phone-verified. Install OVER old, uninstall
  kabhi nahi.

## 2.0.7-PRO (vc172) — Brain gadbadi root fix + SDK v0.4.7 (2026-12-15)
Phone report 19:17 IST (2.0.6): guest reply fetch atka, phir SDK
login lane HUMAN_SIGNIN "password sirf tum daloge", HUD popup
kabhi nahi aaya. Jad: popup ka ekmatra trigger Settings button
tha; auto plan session bina bhi login lane chalata tha (pakka
HUMAN_SIGNIN); popup overlay fail par chup cancel; guest samay
chhota. Skills dono pura (superpowers+gstack, markdown-only).
- **Jarvis:** auto + bina-login plan me login attempt nahi (sirf
  guest; video par HUD popup wala human_required); login chahiye
  tab HUD popup KHUD khule (BrainSigninGate, 10min throttle, band
  karne par tang nahi); popup dialog-first FLAG_SECURE + overlay
  fallback + diagnostic, chup cancel band; Settings ek primary
  HUD button, visible-login secondary; chat budget 180s/cap 90s,
  research 240s/110s (thandi guest lane).
- **SDK v0.4.7 (author order):** source zip me nahi tha, AAR
  bytecode patch — HUMAN_SIGNIN message naya HUD niyam, reply-
  fetch helper 20s->45s, version 0.4.7. Guide Doc-Version 0.4.7
  + update note (R1 HUD niyam). Asal source rebuild author-side
  baki. Password/OTP save kabhi nahi, captcha visible hi.
- **Bada order 19:33 (simple-best):** chat Gemini/ChatGPT, image
  Gemini/ChatGPT login (Flow auto image se hata, explicit choice
  par hi), video Flow, document/image/file/audio/video analysis
  AI Mode guest pehle. Text "image generate karo"/"video banao"
  auto catch (PreRoute BRAIN_IMAGE/VIDEO, LLM intezaar nahi) ->
  provider call -> fetch -> Gallery save/show (Pictures/Jarvis,
  Movies/Jarvis) + download naam. Upload chat jaise: attach ->
  analysis chat me show (audio/video seedha analysis, 20MB cap).
  AI Mode guest atke to helper se live-ask (kahan/kya/aage) ek
  baar, phir agla rasta. Har 1 second status refresh HUD par
  sahi format (kaam + beeta samay). Guest lane bina login jo
  chal sake wahi; login-only par HUD popup.
- Delivered != phone-verified. Install OVER old, uninstall kabhi
  nahi.

## 2.0.6-PRO (vc171) — Auto provider + guide-fix + HUD signin + training (2026-12-15)
User orders 16:37/17:06/17:09/17:10/17:15/17:18 IST. Skills dono pura:
superpowers brainstorming/writing-plans/systematic-debugging/TDD/
verification + gstack office-hours/autoplan/review/qa/ship
(markdown-only). Audit: work/GUIDE_SDK_AUDIT_2.0.6.md (G-1..G-15,
M-1..M-12), training: work/BRAIN_TRAINING_PACK_2.0.6.md.
Guide v0.4.6 pura check + AAR javap saboot: Brain ke saare method
(init/keepAlive/login/loggedIn/state/chat/settings/profile/decide/
image/video/file/analyze/section/flowSettings/library/selfHelp/
command/commandPlan/control/replyText/resultFiles/gadbadi/killAll)
wrapper me hain; email/password API SDK me hai hi nahi.

- **Auto provider:** kaam-anusar kram khud (chat/research Gemini,
  code/website/long-term ChatGPT, live AI Mode guest, image Gemini->
  Flow, video Flow login, file Auto me AI Mode guest pehle), fail/
  quota/timeout/khaali par 10s ruk kar khud dusra rasta, cooldown
  yaad persist, dedupe/idempotency (wahi kaam do baar quota nahi),
  user ko sirf jawab + sab-fail par wajah saaf ek line.
- **Guide-fix P0/P1:** explicit provider/mode STRICT (bina bole dusra
  nahi, file login choice par guest upload kabhi nahi — privacy),
  human/kill/bad_request par wahi ruko (dusra login/captcha nahi),
  video Brain fail par purana browser nahi (dugna credit rok, x1),
  chatWithSettingProfile argument order sahi (profile naam pehle),
  profile keys model_id/profile/requested_model/strict/flow_settings,
  Brain.command host_action/confirmation workflow (chat se "brain
  command ...", haan par confirmed), decide sahi API (chat-JSON
  backup band, human_se_pucho sach), onProgress HUD me, partial
  live sentence + switch par reset, media sab file + count mismatch
  wajah, text-only par "ban gayi" nahi, analyze dobara upload nahi,
  Brain OFF = keepAlive band + killAll, gadbadi copy pura, state
  saaf Hinglish, chatWithSettings/profile asal workflow.
- **HUD popup signin (author ka naya niyam, guide R1 se takraav):**
  guide R1 kehta hai password system kabhi nahi leta/bharta; SDK
  author ne 17:09 naya design diya, user ne 17:10 confirm kiya —
  HUD popup email-password, Jarvis background signin, ek signin se
  teeno automatic verify, password/OTP SAVE KABHI NAHI (one-time
  CharArray, use ke baad mitao, log/memory/disk/chat kahin nahi),
  FLAG_SECURE, sirf accounts.google.com origin par bharna, OTP HUD
  popup me, captcha visible screen par hi (solve kabhi nahi),
  Brain.login (Google page par khud) fallback hamesha. Guide
  Doc-Version badalna author ka kaam baki hai — bina uske ye
  guide-viruddh introduction hai, sach yahi likha hai.
- **Training pack:** BrainTrainPolicy deterministic (classify,
  login throttle, selfHelp niyam, redact, userLineSafe) + 14 pattern
  seed trained_pack_2060, pending kaam login ke baad khud pura
  ("dobara bolo" nahi), guide + SDK vyavhaar dono sikhaya (partial/
  progress, delivery files, error code, strict setting, lane/quota).
- **SDK pura test:** Settings me "SDK pura test" button — guest
  reply, auto research/live, image, decide sab SDK API se hi
  (provider par khud ja kar nahi), har kadam pass/fail wajah ke
  saath; video test alag button (credit approval, login chahiye).
  Asal guest/signin (saved session)/image/video/reply phone par hi
  sabit hoga — VM/mock asal proof nahi (guide S0). Password chat
  me kabhi nahi manga jayega.
- **Sach seema:** licence kagaz nahi, quota chhota, account restrict
  risk, Google WebView signin rok sakta hai (secureBlock par visible
  login fallback), ek job alag cancel nahi. Delivered != phone-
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
