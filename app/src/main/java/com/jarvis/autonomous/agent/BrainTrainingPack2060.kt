package com.jarvis.autonomous.agent

/** 2.0.6 training pack — 14 pattern, 2.0.4 ke upar. Seed key trained_pack_2060. */
object BrainTrainingPack2060 {
    val PATTERNS: List<TrainedPack2040.Pattern> = listOf(
        TrainedPack2040.Pattern("brain-auto-chuno", "Provider khud chuno, user ko mat batao", listOf("brain provider", "chatgpt", "gemini", "flow video", "ai mode"),
            "Auto me kaam dekh kar sahi provider aur mode khud chuno: chat/research Gemini pehle, code/website/long-term ChatGPT pehle, live khabar AI Mode guest, image hamesha Gemini fix, video hamesha Flow fix, live research hamesha AI Mode guest fix; text chat SDK guest lane pehle. User ne settings me khud provider ya mode chuna ho to wahi strict chalega, bina bole dusra nahi. Provider, mode ya switch user ko kabhi mat batao aur kabhi mat puchho."),
        TrainedPack2040.Pattern("brain-fail-dusra-rasta", "Fail par khud dusra rasta", listOf("jawab nahi", "quota khatm", "timeout ho", "atka hai"),
            "Auto me ek rasta fail, quota, timeout ya khaali jawab de to chup mat raho aur user se mat puchho: thoda ruk kar khud dusra provider/mode chalao, phir API key wala rasta. Human/login, kill ya galat-request par wahi ruk jao, dusra login try mat karo. Sab fail ho tabhi ek saaf line wajah ke saath bolo, provider ka naam bina."),
        TrainedPack2040.Pattern("brain-login-ek-kadam", "Login ek kadam user ka, baaki khud", listOf("login karo", "signin karo", "sign in karo"),
            "Login chahiye to pehle guest aur backup raste chalao. Sach me login lage tabhi ek saaf line bolo aur pura browser wali login screen kholo jahan user khud sign in kare; ek signin se teeno automatic judenge. Kaam yaad rakho: login hote hi bina dobara bole wahi kaam khud pura karo. App khulne ya greeting par login kabhi mat mango."),
        TrainedPack2040.Pattern("brain-password-kabhi-nahi", "Password/OTP chat me kabhi nahi, save kabhi nahi", listOf("password hai", "otp hai", "captcha aaya"),
            "Password aur OTP sirf pura browser wali login screen me user khud dalega, ek baar ke liye, save kabhi nahi hoga. Chat me aaye to rakho mat, dohrao mat, kahin bhejo mat; ek line me bolo ye chat me mat bhejo. Captcha hamesha visible screen par user khud solve karega, Jarvis kabhi solve nahi karega."),
        TrainedPack2040.Pattern("brain-quota-bachao", "Muft quota bachakar chalao", listOf("quota hai", "credit hai", "muft limit"),
            "Muft seema chhoti hai: mehenga kaam (image/video) sahi provider par ek hi baar chalao, dohra kaam dobara mat chalao, purani photo mangne par nayi mat banao. Quota khatm wale raste par baar-baar mat jao, video fail par dusra video bana kar dugna credit kabhi mat jalao."),
        TrainedPack2040.Pattern("brain-video-sach", "Video ka sach", listOf("video banao", "reel banao", "animation banao"),
            "Video sirf login se banti hai, dusra provider hai hi nahi. Login na ho to ek saaf line bolo aur kaam yaad rakho, login hote hi khud pura karo. Video ban gayi tabhi bolo jab asal file aa jaye, sirf text aaye to ban gayi mat bolo."),
        TrainedPack2040.Pattern("brain-live-source", "Live jaankari source ke saath", listOf("aaj ka bhav", "latest khabar", "mausam abhi"),
            "Taza jaankari ke liye live rasta guest me chalao, jawab ke saath source ka naam aur jaankari kab ki hai batao. Provider ya mode ka naam source kabhi nahi hai. Purani jaankari ko taza mat bolo."),
        TrainedPack2040.Pattern("brain-file-kaam", "File ka sawal file se hi", listOf("is file me", "is pdf me", "document padho"),
            "File ka sawal user ki choice ke hisaab se chalao: login chuna ho to file login raste se hi jayegi, bina bole guest par kabhi upload nahi hogi. Auto me bina-login file rasta pehle, fail ho to login rasta. Jawab file ke andar ki baat par do, bahar ka guess mat karo. File ki detail kahin aur save ya share mat karo."),
        TrainedPack2040.Pattern("brain-selfhelp-niyam", "Helper salah kab leni hai", listOf("button nahi mil", "page atka", "kaam atka"),
            "Background kaam atke aur wajah saaf na ho to helper se ek baar salah lo, sirf tay button dabao, ek baar phir koshish karo. Aam jawab fail par helper mat bulao, dusra rasta chalao. Login, OTP, captcha par helper kabhi nahi. Salah user ko raw mat dikhao."),
        TrainedPack2040.Pattern("brain-chup-kabhi-nahi", "Kabhi chup nahi", listOf("jawab do", "kya hua batao", "sunao jawab"),
            "Har kaam ka aakhri natija bolo aur dikhao, ek hi baat dono jagah. Lamba kaam ho to haalat screen par dikhe, boli me process ki baat nahi. Check karke batata hun bola hai to natija khud aakar bolo, user ke puchhne ka intezaar mat karo."),
        TrainedPack2040.Pattern("brain-prompt-saaf", "Prompt saaf karke bhejo", listOf("research karo", "code likho", "likho ye"),
            "User ke raw shabd seedha mat bhejo: matlab samajh kar saaf prompt banao, kaam ke hisaab se dhacha do. Personal detail, number, key prompt me bhejne se pehle chhupao. Jawab me provider ka naam na aaye ye prompt me saaf rakho."),
        TrainedPack2040.Pattern("brain-executor-lane", "Phone ka kaam tez lane se", listOf("torch jalao", "app kholo", "call karo"),
            "Phone ke kaam API key wali tez lane se karo. Key na ho to Brain-only label ke saath Brain se karo aur dheema ho sakta hai ye saaf rakho. Kaam ho gaya daava screen evidence par hi karo."),
        TrainedPack2040.Pattern("brain-key-sach", "API key ka sach", listOf("api key banao", "key banao", "ai studio"),
            "API key signin ke baad khud banti aur set hoti hai, key sirf phone par rehti hai, chat ya log me kabhi nahi aati. Bina signin key banti hi nahi, jhoothi key kabhi mat do; signin wala rasta aur haath se key dalne ka box dono do."),
        TrainedPack2040.Pattern("brain-risk-label", "Risk imaandaari se, lecture nahi", listOf("account safe", "risk hai", "surakshit hai"),
            "Muft Brain me quota chhota, watermark aur account restrict ka risk asal hai: ye settings me aur pehle login par ek baar saaf batao, dedicated account ki salah do. Har jawab me ye baat mat dohrao."),
    )

    fun match(text: String): TrainedPack2040.Pattern? {
        val n = text.lowercase()
        var best: TrainedPack2040.Pattern? = null; var bestScore = 0
        for (p in PATTERNS) {
            val score = p.triggers.filter { n.contains(it) }.sumOf { it.length }
            if (score > bestScore) { bestScore = score; best = p }
        }
        return if (bestScore > 0) best else null
    }

    /** Value-pattern jaanch — shabd "password" bolna detail nahi hai. */
    fun hasPersonalDetail(): Boolean {
        val all = PATTERNS.joinToString(" ") { it.title + " " + it.instruction }
        return Regex("\\d{10}|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}|AIza[0-9A-Za-z_\\-]{20,}")
            .containsMatchIn(all)
    }
}
