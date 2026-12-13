# APP_NOTES — Jarvis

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
