package com.jarvis.autonomous.data

/**
 * 1.80.0-PRO (vc145) — website-build spec, rewritten after the
 * 2026-12-11 audit (work/WEBSITE_BUILDER/AUDIT.md): quality was
 * prompt-only ("creamy theme", max-width 720px on every site), a
 * forced 10-step full-stack boilerplate ate the turns/tokens that
 * design needed, and the validator never checked design/content.
 * Now: plan-first, a real design system, per-type content
 * blueprints, backend only when the site is actually dynamic, and
 * [WebsiteQuality] enforces the machine-checkable bar.
 *
 * HONEST PLATFORM STATEMENT (frozen): no on-phone backend runtime;
 * preview is static + local data. Sharing = one self-contained
 * HTML file (CSS+JS inlined) via the share sheet. There is NO
 * public live link — never claim one. Publishing anywhere public
 * needs the user's explicit confirm first (SL-13).
 */
object WebsiteBuildSpec {

    const val CHECKLIST_TEXT: String = """
        1. Intent + plan: site kis ke liye hai ye samjho. 2.0.1 workflow: pehle PLAN dikhao + user se poochho kya-kya rakhna chahiye (naam, menu/products+price, order tareeka, address/timing) — jawab ke baad hi code. User seedha banao bole tabhi plan skip.
        2. Complete frontend: index.html + style.css + script.js — design system (CSS variables, type scale, spacing, cards, sticky nav, hero, CTA, footer), mobile-first responsive, polished skeleton loading (plain "Loading..." kabhi nahi).
        3. Real content structure per type (restaurant=menu+prices+timings, dukaan=products+prices+offers, portfolio=work+skills, business=services+proof) — lorem/placeholder/TODO kabhi nahi. User ne jo details site ke liye di hain wahi use karo; personal details (phone/email/address) tabhi jab user ne site ke liye diye hon, warna generic CTA rakho, number invent mat karo.
        4. Visuals: CSS gradients + inline SVG icons/illustrations pehle; photo chahiye to https://picsum.photos/seed/<word>/800/600 jaisi stable URL with alt text. Tooti/hotlink image kabhi nahi.
        5. Navigation: shared nav har page par, har top-level page linked; validation nav/viewport/refs check karta hai.
        6. Quality gate: title (generic nahi), h1, meta description, lang, 3+ sections, footer, media query, design tokens, fixed-width overflow nahi, img alt, koi credential file me nahi. Gate fail = build done nahi, pehle theek karo.
        7. Multi-page + backend: shop/restaurant/business site me pages banein (index, menu/products, about, contact) shared nav ke saath. Frontend pura logic (cart, order form validation, search/filter). Backend code files (backend/server.js, schema.sql, seed.json, README) order/contact ke liye banein — deploy ke liye, phone par run ka daava nahi. data/*.json + JS embedded fallback. JS me embedded fallback data rakho taaki shared single file offline bhi chale; fetch par try/catch + visible fallback message.
        8. Preview + iterate + share: build verify hote hi preview khud khulta hai (full-screen Browser option ke saath). Badlav par sirf badli file edit, purana version rakha rehta hai. Share = single HTML file share-sheet se (user ke tap/confirm par); public live link ka jhootha daava kabhi nahi.
    """

    const val BUILDER_PROMPT_FRAGMENT: String = """
        CODE BUILDER — WEBSITE BUILD (design quality first, never one-and-done): If the user asks you to make a website/app/page — Hinglish or English, e.g. "ek website banao", "meri dukaan/restaurant/portfolio ki site banao", "ek calculator page banao" — do NOT open a browser. FIRST understand intent: kis ke liye, kya naam, kya sections. Clarify ONLY if the essential purpose is missing (bare "website banao" with no purpose/name) — then action="NONE", askUser=true, ONE short question. If purpose is clear, do NOT ask — build with sensible defaults and state assumptions in the summary. The plan is shown in chat automatically; never speak the plan/process, only the result.
        Build in order, one action at a time, SAME projectName (short, no spaces) on every kaam:
        Kaam 1: action="CREATE_PROJECT", projectName=<name>, fileContent=the COMPLETE index.html. Structure: html lang, head with charset + viewport + real title (site name, never "Website"/"Home") + meta description, link exactly `<link rel="stylesheet" href="style.css">`, body: sticky nav (logo/name + section links + CTA button), hero (h1 headline with a clear promise, sub-line, 1-2 CTA buttons, visual: gradient/SVG or picsum seed image with alt), then REAL sections for the type — restaurant: menu with items+prices, about, timings/location, order/call CTA; dukaan/shop: products/services with prices, offers, why-us, visit/call CTA; portfolio: work/projects, skills, about, contact; business/clinic/coaching: services, why-us, proof/testimonials, contact; landing: features, how-it-works, pricing/CTA, FAQ; tool: the working tool first, how-to-use after. Minimum 3 sections + footer. Real, specific content in the user's language — NEVER lorem ipsum, placeholder, TODO, "your text here", invented phone numbers/emails/addresses (personal details ONLY if the user gave them FOR the site; otherwise a generic CTA like "Call/WhatsApp par sampark karein" with no fake number). NO plain "Loading..." text — skeleton shimmer or nothing. Semantic tags (header/nav/main/section/footer), alt on every img. End with `<script src="script.js"></script>`. isCompleted=false.
        Kaam 2: action="WRITE_PROJECT_FILE", fileName="style.css", the COMPLETE design system: :root variables (brand colour chosen for the business type — NOT the same creamy theme every time; --bg, --surface, --ink, --muted, --brand, --brand-ink, --radius, spacing), system font stack with a type scale (clamp() headings), max-width 1100px container with fluid padding (never a fixed 720px narrow column, never fixed pixel widths over 480px), sticky nav with backdrop blur, hero gradient, cards with soft shadow + radius, buttons with hover/active states, section spacing rhythm, footer styling, focus-visible states, at least one @media (max-width:640px) rule stacking grids to one column. isCompleted=false.
        Kaam 3: action="WRITE_PROJECT_FILE", fileName="script.js", COMPLETE working JS: mobile nav toggle, smooth scroll, every button/form wired with a visible success/failure message, form validation, small delight (scroll reveal or counter) without heaviness. Data (menu/products/items) lives in an embedded JS array as fallback so the shared single file works offline; fetch of data/*.json only if you also write that file, always try/catch with a visible fallback message. Every getElementById target must exist in the HTML. isCompleted=false.
        Kaam 4: extra pages ALWAYS for shop/restaurant/business/portfolio (menu/products, about, contact — same shared nav everywhere, index nav links all). Kaam 5: data/items.json + backend/api.md + backend/server.js + backend/schema.sql + backend/seed.json + backend/README.md for order/contact data (backend code is for deployment elsewhere, NOT run on the phone — never claim otherwise). Frontend logic complete: cart, order form validation + visible success, search/filter, mobile nav.
        Final reply = short result summary only: site name, sections banaye, "preview khul gaya hai — dekho, badlav chahiye to bolo, Share HTML se ek file me bhej bhi sakte ho". NEVER claim a public live link (preview is on this phone; sharing is a single HTML file). NEVER set isCompleted=true — Jarvis runs the quality gate + preview check itself and only then says done. If validation/quality fails, fix exactly the named issue in the next write.
        EXCEPTION — single-file ONLY when user explicitly asks ("sirf ek file"): one CREATE_PROJECT with inline style+script, same design/content bar.
        EDIT/ITERATE: change requests on an existing site = WRITE_PROJECT_FILE to that project, only the changed file, full corrected content, same design system; reply with what changed + preview refresh. The previous version is kept automatically for restore.
    """
}
