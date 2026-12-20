# GeminiBrainSDK — version note (2.3.2, audit B1)

- File: `GeminiBrainSDK-v1.0.0.aar` (15,719 B)
- SHA-256: `a3a879de44b8a0b20369c75768dd2308563cf472014a3f8cd8c92472bc4e5410`
- Package: `com.raj.geminibrain` (user ka apna SDK)
- Kaam: bina login, bina API key, Gemini website raste se
  guest text chat, streaming partial, captcha par browser
  saamne (`showBrowser`), model list, newChat, waitingCount.
- Seema sach: image/video/live/file/signin SDK se NAHI hota —
  wo browser lane (Gemini/Flow/AI Mode guest) ka kaam hai.
- Source repo me NAHI hai, sirf binary hai — andar ka WebView
  profile / cookie vyavhaar code se verify nahi hota. Guest
  sach me guest hai ya login cookie use karta hai, ye
  phone-proof hai (Brain Test "SDK asal test" button se
  jawab naap sakte ho). Delivered != phone-verified.
- Upgrade rasta: naya AAR aaye to version file naam + ye
  note + SHA ek saath badlo, Brain Test asal test chalao,
  phir hi release.
