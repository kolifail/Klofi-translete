package com.klofi.translator

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Store {
    private lateinit var p: SharedPreferences
    fun init(c: Context) { p = c.applicationContext.getSharedPreferences("klofi", Context.MODE_PRIVATE) }
    private fun gs(k: String, d: String) = p.getString(k, d) ?: d
    private fun ss(k: String, v: String) { p.edit().putString(k, v).apply() }
    private fun gi(k: String, d: Int) = p.getInt(k, d)
    private fun si(k: String, v: Int) { p.edit().putInt(k, v).apply() }
    private fun gb(k: String, d: Boolean) = p.getBoolean(k, d)
    private fun sb(k: String, v: Boolean) { p.edit().putBoolean(k, v).apply() }

    var bubbleSize get() = gi("size", 62); set(v) { si("size", v) }
    var bubbleAlpha get() = gi("alpha", 96); set(v) { si("alpha", v) }
    var bubbleY get() = gi("by", 320); set(v) { si("by", v) }
    var side get() = gs("side", "right"); set(v) { ss("side", v) }
    var snap get() = gb("snap", true); set(v) { sb("snap", v) }
    var autoCopy get() = gb("autoCopy", false); set(v) { sb("autoCopy", v) }
    var showOriginal get() = gb("orig", true); set(v) { sb("orig", v) }
    var showUrdu get() = gb("urdu", false); set(v) { sb("urdu", v) }
    var caps get() = gb("caps", true); set(v) { sb("caps", v) }
    var tone get() = gs("tone", "asis"); set(v) { ss("tone", v) }

    fun arr(k: String): JSONArray = try { JSONArray(gs(k, "[]")) } catch (e: Exception) { JSONArray() }
    fun obj(k: String): JSONObject = try { JSONObject(gs(k, "{}")) } catch (e: Exception) { JSONObject() }

    fun learnKey(src: String) = "auto|ur|" + src.trim()
    fun learn() = obj("learn")
    fun putLearn(src: String, out: String) {
        val o = obj("learn")
        o.put(learnKey(src), JSONObject().put("out", out).put("ts", System.currentTimeMillis()))
        ss("learn", o.toString())
    }
    fun cache() = obj("cache")
    fun putCache(src: String, out: String, urdu: String) {
        val o = obj("cache")
        o.put(learnKey(src), JSONObject().put("out", out).put("urdu", urdu).put("ts", System.currentTimeMillis()))
        if (o.length() > 300) {
            val keys = o.keys().asSequence().toList().sortedBy { o.optJSONObject(it)?.optLong("ts") ?: 0L }
            val extra = o.length() - 300
            for (i in 0 until extra) o.remove(keys[i])
        }
        ss("cache", o.toString())
    }
    fun clearCache() { ss("cache", "{}") }

    fun history() = arr("hist")
    fun addHistory(src: String, out: String, engine: String, emotion: String) {
        val a = arr("hist"); val n = JSONArray()
        n.put(JSONObject().put("id", System.currentTimeMillis().toString())
            .put("src", src).put("out", out).put("engine", engine)
            .put("emo", emotion).put("ts", System.currentTimeMillis()))
        for (i in 0 until a.length()) if (i < 99) n.put(a.getJSONObject(i))
        ss("hist", n.toString())
    }
    fun delHistory(id: String) {
        val a = arr("hist"); val n = JSONArray()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.optString("id") != id) n.put(o) }
        ss("hist", n.toString())
    }
    fun clearHistory() { ss("hist", "[]") }

    fun glossary() = arr("gloss")
    fun addGloss(a: String, b: String) { val x = arr("gloss"); x.put(JSONObject().put("a", a).put("b", b)); ss("gloss", x.toString()) }
    fun delGloss(i: Int) {
        val a = arr("gloss"); val n = JSONArray()
        for (j in 0 until a.length()) if (j != i) n.put(a.getJSONObject(j))
        ss("gloss", n.toString())
    }
    fun backup(): String = JSONObject().put("hist", history()).put("learn", learn()).put("gloss", glossary()).toString()
    fun restore(json: String): Boolean = try {
        val j = JSONObject(json)
        if (j.has("hist")) ss("hist", j.getJSONArray("hist").toString())
        if (j.has("learn")) ss("learn", j.getJSONObject("learn").toString())
        if (j.has("gloss")) ss("gloss", j.getJSONArray("gloss").toString())
        true
    } catch (e: Exception) { false }
}

object RomanUrdu {
    private val DIAC = mapOf('ā' to "aa", 'ī' to "i", 'ū' to "u", 'ē' to "e", 'ō' to "o",
        'ṅ' to "n", 'ñ' to "n", 'ṇ' to "n", 'ṭ' to "t", 'ḍ' to "d", 'ṛ' to "r", 'ṟ' to "r",
        'ṣ' to "s", 'ś' to "sh", 'ḥ' to "h", 'ẓ' to "z", 'ẕ' to "z", 'ġ' to "gh", 'ḳ' to "q",
        'ḵ' to "kh", 'ż' to "z", 'ã' to "an", 'ẽ' to "en", 'ĩ' to "in", 'õ' to "on", 'ũ' to "un",
        'ṁ' to "n", 'ṃ' to "n", 'ḷ' to "l", 'ʼ' to "", 'ʻ' to "", 'ː' to "", 'ʾ' to "", 'ʿ' to "")
    private val NORM = mapOf("kyaa" to "kya", "nahiin" to "nahi", "nahin" to "nahi", "men" to "mein",
        "main" to "mein", "huun" to "hoon", "hun" to "hoon", "thiik" to "theek", "thik" to "theek",
        "ham" to "hum", "vo" to "woh", "wo" to "woh", "ye" to "yeh", "kiyaa" to "kiya",
        "gayaa" to "gaya", "gayii" to "gayi", "rahaa" to "raha", "rahii" to "rahi",
        "kartaa" to "karta", "kartii" to "karti", "hotaa" to "hota", "hotii" to "hoti",
        "muhabbat" to "mohabbat", "zindagii" to "zindagi", "achchhaa" to "acha", "achhaa" to "acha",
        "achchha" to "acha", "achha" to "acha", "achchhi" to "achi", "achhi" to "achi",
        "bahut" to "bohat", "jyada" to "zyada", "ziyaada" to "zyada", "thoda" to "thora",
        "thodi" to "thori", "thodaa" to "thora", "kuchh" to "kuch", "abhii" to "abhi",
        "kahaan" to "kahan", "kyon" to "kyun", "kyonki" to "kyunke", "kyunki" to "kyunke",
        "kitnaa" to "kitna", "kitnii" to "kitni", "bhaaii" to "bhai", "bhaii" to "bhai",
        "behan" to "behen", "khushii" to "khushi", "udaas" to "udas", "naaraz" to "naraz",
        "salaam" to "salam", "paanii" to "pani", "khaanaa" to "khana", "takliif" to "takleef",
        "ummiid" to "umeed", "aasaan" to "aasan", "jaldii" to "jaldi", "hameshaa" to "hamesha",
        "kabhii" to "kabhi", "shaayad" to "shayad", "zaruur" to "zaroor", "waqaii" to "waqai",
        "khuubsuurat" to "khoobsurat", "pyaaraa" to "pyara", "pyaarii" to "pyari",
        "maafii" to "maafi", "muskuraana" to "muskurana", "muskuraaya" to "muskuraya",
        "kaisaa" to "kaisa", "mubaarak" to "mubarak", "rha" to "raha", "rhi" to "rahi",
        "kr" to "kar", "ap" to "aap", "han" to "haan", "accha" to "acha", "pyar" to "pyaar")
    private val U2R = mapOf("ہے" to "hai", "ہیں" to "hain", "ہوں" to "hoon", "ہو" to "ho",
        "تھا" to "tha", "تھی" to "thi", "تھے" to "the", "تھیں" to "thin", "میں" to "mein",
        "تم" to "tum", "آپ" to "aap", "ہم" to "hum", "وہ" to "woh", "یہ" to "yeh",
        "کا" to "ka", "کی" to "ki", "کے" to "ke", "کو" to "ko", "سے" to "se", "پر" to "par",
        "تک" to "tak", "اور" to "aur", "یا" to "ya", "لیکن" to "lekin", "مگر" to "magar",
        "تو" to "to", "بھی" to "bhi", "ہی" to "hi", "نہیں" to "nahi", "نہ" to "na",
        "کیا" to "kya", "کیوں" to "kyun", "کیسے" to "kaise", "کیسا" to "kaisa", "کیسی" to "kaisi",
        "کہاں" to "kahan", "کب" to "kab", "کون" to "kaun", "کتنا" to "kitna", "کتنی" to "kitni",
        "کتنے" to "kitne", "اچھا" to "acha", "اچھی" to "achi", "اچھے" to "ache", "برا" to "bura",
        "بری" to "buri", "بہت" to "bohat", "زیادہ" to "zyada", "کم" to "kam", "کر" to "kar",
        "کرو" to "karo", "کریں" to "karein", "کرتا" to "karta", "کرتی" to "karti", "کرتے" to "karte",
        "کرنا" to "karna", "ہوا" to "hua", "ہوئی" to "hui", "ہوئے" to "hue", "ہوتا" to "hota",
        "ہوتی" to "hoti", "ہوتے" to "hote", "گیا" to "gaya", "گئی" to "gayi", "گئے" to "gaye",
        "جا" to "ja", "جاؤ" to "jao", "جاتا" to "jata", "جاتی" to "jati", "آ" to "aa",
        "آؤ" to "aao", "آیا" to "aya", "آئی" to "ayi", "آئے" to "aye", "کہ" to "keh",
        "کہو" to "kaho", "کہا" to "kaha", "دے" to "de", "دو" to "do", "دیں" to "dein",
        "دیا" to "diya", "دی" to "di", "لیے" to "liye", "لے" to "le", "لو" to "lo",
        "لیں" to "lein", "لیا" to "liya", "ملا" to "mila", "ملی" to "mili", "دیکھ" to "dekh",
        "دیکھو" to "dekho", "دیکھا" to "dekha", "سن" to "sun", "سنو" to "suno", "جان" to "jaan",
        "چاہیے" to "chahiye", "سکتا" to "sakta", "سکتی" to "sakti", "سکتے" to "sakte",
        "پیار" to "pyaar", "محبت" to "mohabbat", "دل" to "dil", "خوش" to "khush", "خوشی" to "khushi",
        "غم" to "gham", "اداس" to "udas", "رو" to "ro", "ہنس" to "hans", "ہنسا" to "hansa",
        "مسکرایا" to "muskuraya", "غصہ" to "gussa", "ناراض" to "naraz", "ڈر" to "dar",
        "خوف" to "khauf", "شکریہ" to "shukriya", "معاف" to "maaf", "معافی" to "maafi",
        "ہاں" to "haan", "جی" to "ji", "ٹھیک" to "theek", "دوست" to "dost", "یار" to "yaar",
        "بھائی" to "bhai", "بہن" to "behen", "زندگی" to "zindagi", "وقت" to "waqt", "دن" to "din",
        "رات" to "raat", "آج" to "aaj", "کل" to "kal", "اب" to "ab", "ابھی" to "abhi",
        "پھر" to "phir", "یہاں" to "yahan", "وہاں" to "wahan", "سب" to "sab", "کچھ" to "kuch",
        "کوئی" to "koi", "نام" to "naam", "بات" to "baat", "چلو" to "chalo", "رکو" to "ruko",
        "سمجھ" to "samajh", "سمجھا" to "samjha", "پتا" to "pata", "خدا" to "khuda",
        "اللہ" to "Allah", "یاد" to "yaad", "سچ" to "sach", "کھانا" to "khana", "پانی" to "pani",
        "گھر" to "ghar", "کام" to "kaam", "پیسے" to "paise", "بس" to "bas", "درد" to "dard",
        "امید" to "umeed", "کوشش" to "koshish", "مدد" to "madad", "مشکل" to "mushkil",
        "آسان" to "aasan", "جلدی" to "jaldi", "ہمیشہ" to "hamesha", "کبھی" to "kabhi",
        "شاید" to "shayad", "ضرور" to "zaroor", "بالکل" to "bilkul", "خوبصورت" to "khoobsurat",
        "پیارا" to "pyara", "پیاری" to "pyari", "اگر" to "agar", "جب" to "jab", "تب" to "tab",
        "کیونکہ" to "kyunke", "سلام" to "salam", "مبارک" to "mubarak", "الوداع" to "alvida",
        "گلے" to "gale", "زور" to "zor", "نظر" to "nazar", "جھکا" to "jhuka",
        "خطرناک" to "khatarnak", "پیچھے" to "peeche", "ہٹ" to "hat", "آگے" to "aage",
        "بڑھو" to "barho", "استاد" to "ustad")
    private val ASP = mapOf("بھ" to "bh", "پھ" to "ph", "تھ" to "th", "ٹھ" to "th",
        "جھ" to "jh", "چھ" to "chh", "دھ" to "dh", "ڈھ" to "dh", "ڑھ" to "rh", "کھ" to "kh",
        "گھ" to "gh", "نھ" to "nh", "مھ" to "mh", "لھ" to "lh", "وھ" to "wh", "یھ" to "yh")
    private val CHM = mapOf('ا' to "a", 'آ' to "aa", 'ب' to "b", 'پ' to "p", 'ت' to "t",
        'ٹ' to "t", 'ث' to "s", 'ج' to "j", 'چ' to "ch", 'ح' to "h", 'خ' to "kh", 'د' to "d",
        'ڈ' to "d", 'ذ' to "z", 'ر' to "r", 'ڑ' to "r", 'ز' to "z", 'ژ' to "zh", 'س' to "s",
        'ش' to "sh", 'ص' to "s", 'ض' to "z", 'ط' to "t", 'ظ' to "z", 'ع' to "a", 'غ' to "gh",
        'ف' to "f", 'ق' to "q", 'ک' to "k", 'ك' to "k", 'گ' to "g", 'ل' to "l", 'م' to "m",
        'ن' to "n", 'ں' to "n", 'و' to "o", 'ہ' to "h", 'ھ' to "h", 'ء' to "", 'ی' to "i",
        'ي' to "i", 'ے' to "e", 'ۓ' to "e", 'ئ' to "i", 'ؤ' to "o", 'ة' to "a", 'ۃ' to "a")

    private fun strip(s: String): String {
        val b = StringBuilder(); for (c in s) b.append(DIAC[c] ?: c.toString()); return b.toString()
    }
    private fun word(w: String): String {
        U2R[w]?.let { return it }
        val b = StringBuilder(); var i = 0
        while (i < w.length) {
            if (i + 1 < w.length) {
                val two = w.substring(i, i + 2)
                val a = ASP[two]
                if (a != null) { b.append(a); i += 2; continue }
            }
            val c = w[i]; val nx = if (i + 1 < w.length) w[i + 1] else ' '
            when (c) {
                'و' -> b.append(if (i == 0) "w" else if ("اویےآ".contains(nx)) "w" else "o")
                'ہ' -> b.append(if (i == w.length - 1) "a" else "h")
                'ی' -> b.append(if (i == 0) "y" else if ("اویےآ".contains(nx)) "y" else "i")
                'ع' -> b.append(if (i == 0) "a" else "")
                else -> b.append(CHM[c] ?: c.toString())
            }
            i++
        }
        return b.toString()
    }
    private val URDU_RUN = Regex("[\\u0600-\\u06FF\\u0750-\\u077F]+")
    private val LATIN = Regex("[A-Za-z]+")

    fun convert(input: String): String {
        if (input.isBlank()) return input
        var s = strip(input)
        s = s.replace("۔", ".").replace("،", ",").replace("؟", "?").replace("؛", ";")
            .replace("“", "\"").replace("”", "\"").replace("’", "'").replace("‘", "'")
        s = URDU_RUN.replace(s) { word(it.value) }
        s = LATIN.replace(s) { NORM[it.value.lowercase()] ?: it.value }
        s = s.replace(Regex("\\s+([,.!?;:])"), "$1").replace(Regex("[ \\t]{2,}"), " ")
        return s.trim()
    }
    fun tone(s: String, mode: String): String = when (mode) {
        "aap" -> s.replace(Regex("\\b(tumhara|tumhari|tumhare|tumhein|tumhe|tum|tujhe|tera|teri|tere|tu|karo)\\b", RegexOption.IGNORE_CASE)) {
            mapOf("tum" to "aap", "tumhara" to "aapka", "tumhari" to "aapki", "tumhare" to "aapke",
                "tumhe" to "aapko", "tumhein" to "aapko", "tu" to "aap", "tera" to "aapka",
                "teri" to "aapki", "tere" to "aapke", "tujhe" to "aapko", "karo" to "karein")[it.value.lowercase()] ?: it.value
        }
        "tum" -> s.replace(Regex("\\b(aapka|aapki|aapke|aapko|aap|karein)\\b", RegexOption.IGNORE_CASE)) {
            mapOf("aap" to "tum", "aapka" to "tumhara", "aapki" to "tumhari", "aapke" to "tumhare",
                "aapko" to "tumhe", "karein" to "karo")[it.value.lowercase()] ?: it.value
        }
        else -> s
    }
}

object LineLock {
    class P(var v: String, var u: String, val keep: Boolean,
            val lead: String = "", val trail: String = "",
            val open: String = "", val close: String = "", val kind: String = "text")
    class Prep(val lines: List<List<P>>, val jobs: List<P>, val src: String)

    private val TOKEN = Regex(
        "(https?://\\S+|www\\.\\S+|[\\w.+-]+@[\\w-]+\\.[\\w.]{2,}|`[^`\\n]+`" +
        "|@[A-Za-z0-9_]{2,}|#[A-Za-z0-9_]{2,}|\\*[^*\\n]{1,90}\\*" +
        "|\\[[^\\]\\n]{1,90}\\]|\\([^)\\n]{1,90}\\)" +
        "|[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}\\x{1F1E6}-\\x{1F1FF}]+" +
        "|\\d+(?:[.,]\\d+)?%?)")
    private val SPEAKER = Regex("^(\\s*)([A-Za-zÀ-ÿ\\u0600-\\u06FF][A-Za-zÀ-ÿ\\u0600-\\u06FF0-9 .'_-]{0,24}:)(\\s*)")
    val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}]+")

    private fun addText(ps: MutableList<P>, s: String) {
        if (s.isBlank()) { ps.add(P(s, s, true)); return }
        val lead = s.takeWhile { it == ' ' || it == '\t' }
        val trail = s.takeLastWhile { it == ' ' || it == '\t' }
        ps.add(P(s.trim(), "", false, lead, trail))
    }
    fun prepare(src: String): Prep {
        val lines = src.split("\n").map { line ->
            val ps = mutableListOf<P>()
            var rest = line
            val sp = SPEAKER.find(rest)
            if (sp != null) { ps.add(P(sp.value, sp.value, true, kind = "speaker")); rest = rest.substring(sp.value.length) }
            var last = 0
            for (m in TOKEN.findAll(rest)) {
                if (m.range.first > last) addText(ps, rest.substring(last, m.range.first))
                val v = m.value
                val isAct = v.length > 2 &&
                    ((v.startsWith("*") && v.endsWith("*")) || (v.startsWith("[") && v.endsWith("]")) ||
                     (v.startsWith("(") && v.endsWith(")"))) && v.any { it.isLetter() }
                if (isAct) ps.add(P(v.substring(1, v.length - 1), "", false,
                    open = v.first().toString(), close = v.last().toString(), kind = "action"))
                else ps.add(P(v, v, true, kind = "keep"))
                last = m.range.last + 1
            }
            if (last < rest.length) addText(ps, rest.substring(last))
            ps
        }
        return Prep(lines, lines.flatten().filter { !it.keep }, src)
    }
    fun assemble(p: Prep, roman: Boolean): String =
        p.lines.joinToString("\n") { ps ->
            ps.joinToString("") { x ->
                when {
                    x.keep -> x.v
                    x.kind == "action" -> x.open + (if (roman) x.v else x.u.ifBlank { x.v }) + x.close
                    else -> x.lead + (if (roman) x.v else x.u.ifBlank { x.v }) + x.trail
                }
            }
        }
    data class Verify(val linesA: Int, val linesB: Int, val emoA: Int, val emoB: Int,
                      val actA: Int, val actB: Int, val spA: Int, val spB: Int) {
        val linesOk get() = linesA == linesB
        val emoOk get() = emoB >= emoA
        val actOk get() = actB >= actA
        val spOk get() = spB >= spA
        val allOk get() = linesOk && emoOk && actOk && spOk
        fun text() = "lines $linesB/$linesA ${if (linesOk) "OK" else "WARN"} | emoji $emoB/$emoA ${if (emoOk) "OK" else "WARN"} | action $actB/$actA ${if (actOk) "OK" else "WARN"} | speaker $spB/$spA ${if (spOk) "OK" else "WARN"}"
    }
    private fun acts(s: String) = TOKEN.findAll(s).count {
        val v = it.value
        v.length > 2 && ((v.startsWith("*") && v.endsWith("*")) || (v.startsWith("[") && v.endsWith("]")) || (v.startsWith("(") && v.endsWith(")")))
    }
    private fun speakers(s: String) = s.split("\n").count { SPEAKER.containsMatchIn(it) }
    fun verify(a: String, b: String) = Verify(a.split("\n").size, b.split("\n").size,
        EMOJI.findAll(a).count(), EMOJI.findAll(b).count(), acts(a), acts(b), speakers(a), speakers(b))
}

object Translator {
    data class Result(val ok: Boolean, val roman: String, val urdu: String, val source: String,
                      val engine: String, val emotion: String, val verify: LineLock.Verify?,
                      val error: String = "", val learned: Boolean = false,
                      val pairs: List<Pair<String, String>> = emptyList())
    private data class Eng(val tr: String, val ro: String, val det: String, val name: String)

    private fun readStream(c: HttpURLConnection): String {
        val code = c.responseCode
        val stream = if (code >= 400) c.errorStream else c.inputStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        c.disconnect()
        if (code >= 400) throw Exception("HTTP $code")
        return body
    }
    private fun post(url: String, body: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 12000; c.readTimeout = 12000
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        c.doOutput = true
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return readStream(c)
    }
    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        return readStream(c)
    }
    private fun gtx(q: String, sl: String, tl: String): Eng {
        val u = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$tl&dt=t&dt=rm"
        val j = JSONArray(post(u, "q=" + URLEncoder.encode(q, "UTF-8")))
        val segs = j.getJSONArray(0)
        val tr = StringBuilder(); val ro = StringBuilder()
        for (i in 0 until segs.length()) {
            val s = segs.optJSONArray(i) ?: continue
            if (!s.isNull(0)) tr.append(s.optString(0))
            if (s.length() > 2 && !s.isNull(2)) ro.append(s.optString(2))
        }
        if (tr.isEmpty()) throw Exception("empty")
        return Eng(tr.toString(), ro.toString(), j.optString(2, sl), "Google AI")
    }
    private fun lingva(q: String, sl: String, tl: String): Eng {
        for (h in listOf("lingva.ml", "lingva.lunar.icu")) {
            try {
                val j = JSONObject(get("https://$h/api/v1/$sl/$tl/" + URLEncoder.encode(q, "UTF-8")))
                val t = j.optString("translation")
                if (t.isNotBlank()) return Eng(t, "", j.optJSONObject("info")?.optString("detectedSource") ?: sl, "Lingva AI")
            } catch (e: Exception) {}
        }
        throw Exception("lingva")
    }
    private fun mymemory(q: String, sl: String, tl: String): Eng {
        val src = if (sl == "auto") "en" else sl
        val j = JSONObject(get("https://api.mymemory.translated.net/get?q=" +
            URLEncoder.encode(q.take(450), "UTF-8") + "&langpair=$src|$tl"))
        val t = j.optJSONObject("responseData")?.optString("translatedText") ?: ""
        if (t.isBlank()) throw Exception("mm")
        return Eng(t, "", src, "MyMemory AI")
    }
    private fun engine(q: String, sl: String, tl: String): Eng =
        try { gtx(q, sl, tl) } catch (e: Exception) {
            try { lingva(q, sl, tl) } catch (e2: Exception) { mymemory(q, sl, tl) }
        }

    fun emotion(t: String): String = when {
        Regex("(love|miss you|missed you|hug|kiss|dear|darling)|[\\x{1F60D}\\x{1F970}\\x{1F618}\\x{2764}\\x{1F495}]", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "Pyaar"
        Regex("(happy|glad|great|awesome|congrat|excited|proud)|[\\x{1F600}-\\x{1F606}\\x{1F60A}\\x{1F389}]", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "Khushi"
        Regex("(sad|sorry|cry|alone|hurt|lonely|tears)|[\\x{1F622}\\x{1F62D}\\x{1F494}\\x{1F614}]", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "Gham"
        Regex("(angry|hate|stupid|idiot|shut up|furious)|[\\x{1F620}\\x{1F621}\\x{1F92C}]", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "Gussa"
        Regex("(scared|afraid|worried|nervous|danger)|[\\x{1F628}\\x{1F630}\\x{1F631}]", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "Darr"
        Regex("(lol|haha|funny|joke)|[\\x{1F602}\\x{1F923}]", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "Mazaq"
        Regex("\\*[^*]+\\*|\\[[^\\]]+\\]").containsMatchIn(t) -> "Action"
        else -> "Aam"
    }
    private fun glossary(s: String): String {
        var out = s
        val a = Store.glossary()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val x = o.optString("a"); val y = o.optString("b")
            if (x.isBlank() || y.isBlank() || x == y) continue
            out = out.replace(x, y, ignoreCase = true)
        }
        return out
    }

    suspend fun translate(raw: String): Result = withContext(Dispatchers.IO) {
        val text = raw.trim()
        if (text.isBlank()) return@withContext Result(false, "", "", "", "", "Aam", null, "Text khali hai")
        val key = Store.learnKey(text)
        val emo = emotion(text)

        Store.learn().optJSONObject(key)?.let {
            val out = it.optString("out")
            return@withContext Result(true, out, "", "learned", "Sikha hua", emo,
                LineLock.verify(text, out), learned = true, pairs = text.split("\n").zip(out.split("\n")))
        }
        Store.cache().optJSONObject(key)?.let {
            val out = it.optString("out"); val ud = it.optString("urdu")
            return@withContext Result(true, out, ud, "cache", "Cache", emo,
                LineLock.verify(text, out), pairs = text.split("\n").zip(out.split("\n")))
        }
        try {
            val prep = LineLock.prepare(text)
            if (prep.jobs.isEmpty())
                return@withContext Result(true, text, "", "auto", "Kuch nahi", emo, LineLock.verify(text, text))
            val payload = prep.jobs.joinToString("\n") { it.v }
            val e = engine(payload, "auto", "ur")
            var trL: MutableList<String> = e.tr.split("\n").toMutableList()
            var roL: MutableList<String> = e.ro.split("\n").toMutableList()
            if (trL.size != prep.jobs.size) {
                trL = mutableListOf(); roL = mutableListOf()
                for (j in prep.jobs) {
                    val r = try { engine(j.v, "auto", "ur") } catch (ex: Exception) { Eng(j.v, "", "en", "fail") }
                    trL.add(r.tr); roL.add(r.ro)
                }
            }
            for (i in prep.jobs.indices) {
                val tr = trL.getOrElse(i) { prep.jobs[i].v }.trim()
                val ro = roL.getOrElse(i) { "" }.trim()
                prep.jobs[i].u = tr
                prep.jobs[i].v = RomanUrdu.convert(if (ro.isNotBlank()) ro else tr)
            }
            var roman = LineLock.assemble(prep, true)
            val urdu = LineLock.assemble(prep, false)
            roman = glossary(roman)
            roman = RomanUrdu.tone(roman, Store.tone)
            if (Store.caps && text == text.uppercase() && text.length > 3) roman = roman.uppercase()
            val v = LineLock.verify(text, roman)
            Store.putCache(text, roman, urdu)
            Store.addHistory(text, roman, e.name, emo)
            Result(true, roman, urdu, e.det, e.name, emo, v, pairs = text.split("\n").zip(roman.split("\n")))
        } catch (ex: Exception) {
            Result(false, "", "", "", "", emo, null,
                "Engine jawab nahi de raha - internet check karo, thodi dair baad retry. (${ex.message})")
        }
    }
}
