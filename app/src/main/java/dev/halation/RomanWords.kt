package dev.halation

/**
 * How people actually write common Urdu and Hindi words in English letters
 * ("dil", "mohabbat", "nahi"), for the romaniser. A letter-by-letter
 * conversion can't know these: Urdu script leaves out most short vowels
 * (دل comes out as "dl"), and Hindi's spelling keeps a silent final "a"
 * (दिल comes out as "dila").
 *
 * Plain Kotlin (no Android), so it's unit-tested.
 */
object RomanWords {
    /** The usual spelling, or null if it's not a common word. `first`: it starts the line. */
    fun lookup(word: String, first: Boolean): String? {
        val w = normalize(word)
        // میں is both "main" (I) and "mein" (in): at the start of a line it's
        // nearly always "I"; elsewhere, more often "in".
        if (w == URDU_MAIN) return if (first) "main" else "mein"
        return WORDS[w]
    }

    /**
     * One spelling for the same word: drops vowel marks and other optional
     * signs, and folds look-alike letters (Arabic vs Urdu yeh, kaf and heh;
     * Hindi's nukta and moon-dot).
     */
    fun normalize(word: String): String {
        val sb = StringBuilder(word.length)
        for (ch in word) {
            when (ch) {
                in 'ً'..'ٟ', 'ٰ', 'ـ' -> {}    // Arabic short vowels, superscript alef, tatweel
                '‌', '‍', '‎', '‏' -> {}         // zero-width joiners, direction marks
                '़' -> {}                                       // Devanagari nukta (ज़ → ज)
                'ँ' -> sb.append('ं')                      // chandrabindu → anusvara (हूँ → हूं)
                'ي', 'ى' -> sb.append('ی')            // Arabic yeh → Farsi/Urdu yeh
                'ك' -> sb.append('ک')                      // Arabic kaf → keheh
                'ه' -> sb.append('ہ')                      // heh → heh goal
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** Hindi words ending in a consonant: the letter-by-letter "a" on the end isn't said. */
    fun dropsFinalA(word: String): Boolean {
        val last = normalize(word).lastOrNull() ?: return false
        return last in 'क'..'ह' || last in 'क़'..'य़'
    }

    private val URDU_MAIN = normalize("میں")

    private val WORDS: Map<String, String> = buildMap {
        fun add(vararg pairs: Pair<String, String>) { for ((k, v) in pairs) put(normalize(k), v) }
        // ---- Urdu script ----
        add(
            "ہم" to "hum", "تم" to "tum", "تو" to "tu", "آپ" to "aap", "وہ" to "woh", "یہ" to "yeh",
            "میرا" to "mera", "میری" to "meri", "میرے" to "mere", "تیرا" to "tera", "تیری" to "teri", "تیرے" to "tere",
            "ہمارا" to "hamara", "ہماری" to "hamari", "ہمارے" to "hamare",
            "تمہارا" to "tumhara", "تمہاری" to "tumhari", "تمہارے" to "tumhare",
            "اپنا" to "apna", "اپنی" to "apni", "اپنے" to "apne",
            "مجھے" to "mujhe", "مجھ" to "mujh", "تجھے" to "tujhe", "تجھ" to "tujh", "ہمیں" to "humein", "تمہیں" to "tumhein",
            "کو" to "ko", "سے" to "se", "کا" to "ka", "کی" to "ki", "کے" to "ke",
            "ہے" to "hai", "ہیں" to "hain", "ہوں" to "hoon", "ہو" to "ho", "تھا" to "tha", "تھی" to "thi", "تھے" to "thay",
            "گا" to "ga", "گی" to "gi", "گے" to "ge",
            "نہیں" to "nahi", "نہ" to "na", "نا" to "na", "مت" to "mat",
            "اور" to "aur", "بھی" to "bhi", "ہی" to "hi", "تک" to "tak", "پر" to "par", "پہ" to "pe",
            "کیا" to "kya", "کیوں" to "kyun", "کیسے" to "kaise", "کہاں" to "kahan", "کب" to "kab",
            "جب" to "jab", "تب" to "tab", "اب" to "ab", "سب" to "sab", "کچھ" to "kuch", "کوئی" to "koi",
            "کبھی" to "kabhi", "ابھی" to "abhi", "یہاں" to "yahan", "وہاں" to "wahan", "جو" to "jo", "جس" to "jis",
            "جیسے" to "jaise", "ایسے" to "aise", "بس" to "bas", "پھر" to "phir", "ساتھ" to "saath",
            "بن" to "bin", "بنا" to "bina", "بغیر" to "baghair", "لیے" to "liye", "لئے" to "liye", "سا" to "sa", "سی" to "si",
            "دل" to "dil", "جان" to "jaan", "پیار" to "pyaar", "محبت" to "mohabbat", "عشق" to "ishq", "یار" to "yaar",
            "صنم" to "sanam", "زندگی" to "zindagi", "دنیا" to "duniya", "رات" to "raat", "دن" to "din",
            "آنکھیں" to "aankhein", "آنکھ" to "aankh", "آنسو" to "aansoo", "خواب" to "khwaab", "درد" to "dard",
            "غم" to "gham", "خوشی" to "khushi", "بارش" to "baarish", "چاند" to "chaand", "سورج" to "suraj",
            "ستارے" to "sitare", "آسمان" to "aasmaan", "زمین" to "zameen", "راستہ" to "raasta", "راہ" to "raah",
            "منزل" to "manzil", "سفر" to "safar", "وقت" to "waqt", "لمحہ" to "lamha", "پل" to "pal",
            "یاد" to "yaad", "یادیں" to "yaadein", "بات" to "baat", "باتیں" to "baatein", "لب" to "lab",
            "ہونٹ" to "honth", "چہرہ" to "chehra", "دھڑکن" to "dhadkan", "سانس" to "saans", "روح" to "rooh",
            "خدا" to "khuda", "رب" to "rab", "اللہ" to "Allah", "مولا" to "maula", "دعا" to "dua", "وفا" to "wafa",
            "جدائی" to "judaai", "تنہائی" to "tanhaai", "دیوانہ" to "deewana", "دیوانی" to "deewani", "پاگل" to "pagal",
            "حسن" to "husn", "نظر" to "nazar", "نظریں" to "nazrein", "گھر" to "ghar", "شہر" to "shehar",
            "دریا" to "darya", "سمندر" to "samandar", "پھول" to "phool", "خوشبو" to "khushboo", "رنگ" to "rang",
            "آگ" to "aag", "پانی" to "paani", "ساون" to "saawan", "موسم" to "mausam", "بہار" to "bahaar",
            "ہوئی" to "hui", "ہوئے" to "hue", "کر" to "kar", "کرو" to "karo", "کرنا" to "karna", "کرتا" to "karta",
            "کرتی" to "karti", "کرتے" to "karte", "دے" to "de", "دو" to "do", "دیا" to "diya", "دی" to "di",
            "لے" to "le", "لو" to "lo", "لیا" to "liya", "جا" to "ja", "جاؤ" to "jao", "جانا" to "jaana",
            "آ" to "aa", "آؤ" to "aao", "آنا" to "aana", "آیا" to "aaya", "آئی" to "aayi",
            "رہا" to "raha", "رہی" to "rahi", "رہے" to "rahe", "سکتا" to "sakta", "چاہیے" to "chahiye",
            "چاہتا" to "chahta", "چاہتی" to "chahti", "مل" to "mil", "ملنا" to "milna", "ملے" to "mile",
            "دیکھ" to "dekh", "دیکھو" to "dekho", "دیکھا" to "dekha", "سن" to "sun", "سنو" to "suno",
            "کہہ" to "keh", "کہا" to "kaha", "کہو" to "kaho", "بول" to "bol", "بولو" to "bolo",
            "رو" to "ro", "رونا" to "rona", "ہنس" to "hans", "جی" to "ji", "جینا" to "jeena", "مر" to "mar",
            "مرنا" to "marna", "چل" to "chal", "چلو" to "chalo", "چلا" to "chala", "چلی" to "chali",
            "لگا" to "laga", "لگی" to "lagi", "لگے" to "lage", "لگتا" to "lagta",
            "اکیلا" to "akela", "اکیلی" to "akeli", "نیا" to "naya", "نئی" to "nayi", "پرانا" to "purana",
            "سچ" to "sach", "جھوٹ" to "jhoot", "دور" to "door", "پاس" to "paas", "بہت" to "bohat",
            "زیادہ" to "zyada", "کم" to "kam", "اچھا" to "acha", "برا" to "bura", "خوبصورت" to "khoobsurat",
            "پیارا" to "pyaara", "پیاری" to "pyaari", "ٹوٹا" to "toota", "ٹوٹی" to "tooti", "تنہا" to "tanha",
            "خالی" to "khaali",
        )
        // ---- Hindi (Devanagari) ----
        add(
            "मैं" to "main", "में" to "mein", "हम" to "hum", "तुम" to "tum", "तू" to "tu", "तो" to "to",
            "आप" to "aap", "वो" to "woh", "वह" to "woh", "ये" to "yeh", "यह" to "yeh",
            "मेरा" to "mera", "मेरी" to "meri", "मेरे" to "mere", "तेरा" to "tera", "तेरी" to "teri", "तेरे" to "tere",
            "हमारा" to "hamara", "हमारी" to "hamari", "हमारे" to "hamare",
            "तुम्हारा" to "tumhara", "तुम्हारी" to "tumhari", "तुम्हारे" to "tumhare",
            "अपना" to "apna", "अपनी" to "apni", "अपने" to "apne",
            "मुझे" to "mujhe", "मुझ" to "mujh", "तुझे" to "tujhe", "तुझ" to "tujh", "हमें" to "humein", "तुम्हें" to "tumhein",
            "को" to "ko", "से" to "se", "का" to "ka", "की" to "ki", "के" to "ke",
            "है" to "hai", "हैं" to "hain", "हूँ" to "hoon", "हो" to "ho", "था" to "tha", "थी" to "thi", "थे" to "the",
            "गा" to "ga", "गी" to "gi", "गे" to "ge",
            "नहीं" to "nahi", "ना" to "na", "न" to "na", "मत" to "mat",
            "और" to "aur", "भी" to "bhi", "ही" to "hi", "तक" to "tak", "पर" to "par", "पे" to "pe",
            "क्या" to "kya", "क्यों" to "kyun", "कैसे" to "kaise", "कहाँ" to "kahan", "कब" to "kab",
            "जब" to "jab", "तब" to "tab", "अब" to "ab", "सब" to "sab", "कुछ" to "kuch", "कोई" to "koi",
            "कभी" to "kabhi", "अभी" to "abhi", "यहाँ" to "yahan", "वहाँ" to "wahan", "जो" to "jo", "जिस" to "jis",
            "जैसे" to "jaise", "ऐसे" to "aise", "बस" to "bas", "फिर" to "phir", "साथ" to "saath",
            "बिन" to "bin", "बिना" to "bina", "लिए" to "liye", "सा" to "sa", "सी" to "si",
            "दिल" to "dil", "जान" to "jaan", "प्यार" to "pyaar", "मोहब्बत" to "mohabbat", "इश्क़" to "ishq",
            "यार" to "yaar", "सनम" to "sanam", "ज़िंदगी" to "zindagi", "ज़िन्दगी" to "zindagi", "दुनिया" to "duniya",
            "रात" to "raat", "दिन" to "din", "आँखें" to "aankhein", "आँख" to "aankh", "आँसू" to "aansoo",
            "ख़्वाब" to "khwaab", "सपना" to "sapna", "सपने" to "sapne", "दर्द" to "dard", "ग़म" to "gham",
            "ख़ुशी" to "khushi", "खुशी" to "khushi", "बारिश" to "baarish", "हवा" to "hawa", "चाँद" to "chaand",
            "सूरज" to "suraj", "तारे" to "taare", "आसमान" to "aasmaan", "ज़मीन" to "zameen", "रास्ता" to "raasta",
            "राह" to "raah", "मंज़िल" to "manzil", "सफ़र" to "safar", "वक़्त" to "waqt", "वक्त" to "waqt",
            "लम्हा" to "lamha", "पल" to "pal", "याद" to "yaad", "यादें" to "yaadein", "बात" to "baat",
            "बातें" to "baatein", "होंठ" to "honth", "चेहरा" to "chehra", "धड़कन" to "dhadkan", "साँस" to "saans",
            "रूह" to "rooh", "ख़ुदा" to "khuda", "खुदा" to "khuda", "रब" to "rab", "दुआ" to "dua", "वफ़ा" to "wafa",
            "जुदाई" to "judaai", "तन्हाई" to "tanhaai", "दीवाना" to "deewana", "दीवानी" to "deewani",
            "पागल" to "pagal", "नज़र" to "nazar", "घर" to "ghar", "शहर" to "shehar", "दरिया" to "dariya",
            "समंदर" to "samandar", "फूल" to "phool", "ख़ुशबू" to "khushboo", "रंग" to "rang", "आग" to "aag",
            "पानी" to "paani", "सावन" to "saawan", "मौसम" to "mausam", "बहार" to "bahaar",
            "हुआ" to "hua", "हुई" to "hui", "हुए" to "hue", "कर" to "kar", "करो" to "karo", "करना" to "karna",
            "करता" to "karta", "करती" to "karti", "करते" to "karte", "दे" to "de", "दो" to "do", "दिया" to "diya",
            "दी" to "di", "ले" to "le", "लो" to "lo", "लिया" to "liya", "जा" to "ja", "जाओ" to "jao",
            "जाना" to "jaana", "आ" to "aa", "आओ" to "aao", "आना" to "aana", "आया" to "aaya", "आई" to "aayi",
            "रहा" to "raha", "रही" to "rahi", "रहे" to "rahe", "सकता" to "sakta", "चाहिए" to "chahiye",
            "चाहता" to "chahta", "चाहती" to "chahti", "मिल" to "mil", "मिलना" to "milna", "मिले" to "mile",
            "देख" to "dekh", "देखो" to "dekho", "देखा" to "dekha", "सुन" to "sun", "सुनो" to "suno",
            "कह" to "keh", "कहा" to "kaha", "कहो" to "kaho", "बोल" to "bol", "बोलो" to "bolo",
            "रो" to "ro", "रोना" to "rona", "हँस" to "hans", "जी" to "ji", "जीना" to "jeena", "मर" to "mar",
            "मरना" to "marna", "चल" to "chal", "चलो" to "chalo", "चला" to "chala", "चली" to "chali",
            "लगा" to "laga", "लगी" to "lagi", "लगे" to "lage", "लगता" to "lagta",
            "अकेला" to "akela", "अकेली" to "akeli", "नया" to "naya", "नई" to "nayi", "सच" to "sach",
            "झूठ" to "jhooth", "दूर" to "door", "पास" to "paas", "बहुत" to "bahut", "ज़्यादा" to "zyada",
            "कम" to "kam", "अच्छा" to "accha", "बुरा" to "bura", "ख़ूबसूरत" to "khoobsurat", "प्यारा" to "pyaara",
            "प्यारी" to "pyaari", "टूटा" to "toota", "टूटी" to "tooti", "तन्हा" to "tanha", "ख़ाली" to "khaali",
        )
    }
}
