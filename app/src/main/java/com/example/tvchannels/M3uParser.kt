package com.example.tvchannels

/** توحيد النص العربي للبحث: إزالة التشكيل وتوحيد الهمزات والتاء المربوطة. */
fun normalize(s: String): String {
    val sb = StringBuilder(s.length)
    for (c in s.lowercase()) {
        when {
            c in 'ً'..'ٟ' || c == 'ـ' -> Unit
            c == 'أ' || c == 'إ' || c == 'آ' -> sb.append('ا')
            c == 'ة' -> sb.append('ه')
            c == 'ى' -> sb.append('ي')
            else -> sb.append(c)
        }
    }
    return sb.toString().trim()
}

/** تصنيفات عربية مع أيقونات. القناة الواحدة قد تنتمي لعدة تصنيفات (مفصولة بـ ;). */
object Categories {
    private val names = mapOf(
        "news" to ("📰" to "أخبار"),
        "music" to ("🎵" to "أغاني وموسيقى"),
        "movies" to ("🎬" to "أفلام"),
        "series" to ("📺" to "مسلسلات"),
        "sports" to ("⚽" to "رياضة"),
        "kids" to ("🧒" to "أطفال"),
        "animation" to ("🎨" to "رسوم متحركة"),
        "documentary" to ("🎞️" to "وثائقي"),
        "entertainment" to ("🎭" to "ترفيه"),
        "comedy" to ("😂" to "كوميديا"),
        "family" to ("🏠" to "عائلة"),
        "general" to ("📡" to "عامة"),
        "business" to ("💼" to "أعمال"),
        "religious" to ("🕌" to "دينية"),
        "education" to ("🎓" to "تعليمية"),
        "cooking" to ("🍳" to "طبخ"),
        "culture" to ("🏛️" to "ثقافة"),
        "lifestyle" to ("🌿" to "أسلوب حياة"),
        "health" to ("❤️" to "صحة"),
        "science" to ("🔬" to "علوم"),
        "travel" to ("✈️" to "سفر"),
        "weather" to ("⛅" to "طقس"),
        "shop" to ("🛒" to "تسوق"),
        "classic" to ("📼" to "كلاسيكية"),
        "legislative" to ("⚖️" to "برلمان"),
        "public" to ("🏢" to "حكومية"),
        "outdoor" to ("🏕️" to "طبيعة"),
        "relax" to ("🧘" to "استرخاء"),
        "auto" to ("🚗" to "سيارات"),
        "interactive" to ("🕹️" to "تفاعلية")
    )

    /** الأنواع التي تظهر كأيقونات سريعة في الأعلى. */
    val typeKeys = listOf(
        "news", "music", "movies", "series", "sports", "kids",
        "religious", "documentary", "entertainment", "comedy"
    )

    fun label(raw: String): String {
        val k = raw.trim().lowercase()
        val p = names[k]
        return when {
            p != null -> "${p.first} ${p.second}"
            k.isBlank() || k == "undefined" || k == "أخرى" -> "📡 أخرى"
            else -> "📡 ${raw.trim()}"
        }
    }

    fun labels(group: String): List<String> = group.split(';').map { label(it) }.distinct()

    val typeLabels: List<String> = typeKeys.map { label(it) }

    /**
     * الباقات: تُعرَّف بكلمات تظهر في اسم القناة. لإضافة باقة جديدة أضف سطراً هنا
     * (الكلمات بالإنجليزية أو العربية، بحروف صغيرة).
     */
    private val bouquets: List<Pair<String, List<String>>> = listOf(
        "📦 إم بي سي" to listOf("mbc", "ام بي سي"),
        "📦 بي إن سبورت" to listOf("bein", "be in sport", "بي ان سبورت"),
        "📦 الجزيرة" to listOf("jazeera", "الجزيره"),
        "📦 روتانا" to listOf("rotana", "روتانا"),
        "📦 أو إس إن" to listOf("osn"),
        "📦 دبي" to listOf("dubai", "دبي"),
        "📦 أبوظبي" to listOf("abu dhabi", "abudhabi", "ابوظبي"),
        "📦 سكاي نيوز" to listOf("sky news", "سكاي نيوز"),
        "📦 بي بي سي" to listOf("bbc"),
        "📦 نتفليكس" to listOf("netflix", "نتفليكس"),
        "🇹🇷 تركي" to listOf("turk", "turkish", "تركي", "تركيا", "dizi"),
        "🗣️ مدبلج" to listOf("dubbed", "dublaj", "مدبلج", "مدبلجه", "دوبلاج")
    ).map { (label, keys) -> label to keys.map { normalize(it) } }

    val bouquetLabels: List<String> = bouquets.map { it.first }

    private val inferRules: List<Pair<String, List<String>>> = listOf(
        label("movies") to listOf("movie", "movies", "film", "films", "vod", "cinema", "افلام", "فيلم", "سينما"),
        label("series") to listOf("series", "serie", "dizi", "drama", "مسلسل", "مسلسلات", "حلقات")
    )

    /** يستنتج نوع المحتوى (أفلام/مسلسلات) من الاسم أو المجموعة، لقوائم الأفلام والمسلسلات. */
    fun inferred(normText: String): List<String> {
        val padded = " " + normText.replace(Regex("[^\\p{L}\\p{N}]+"), " ") + " "
        return inferRules.filter { (_, keys) -> keys.any { padded.contains(" $it ") || (it.length > 3 && it[0] > 'ؠ' && padded.contains(it)) } }
            .map { it.first }
    }

    fun bouquetsOf(normName: String): List<String> =
        bouquets.filter { (_, keys) -> keys.any { normName.contains(it) } }.map { it.first }
}

data class Channel(
    val name: String,
    val url: String,
    val logo: String?,
    val group: String,
    val referrer: String? = null,
    val userAgent: String? = null,
    /** رمز الدولة بحرفين كبيرين (مثل SA) أو فارغ إن لم يُعرف. */
    val country: String = ""
) {
    val norm: String = normalize(name)
    val categories: List<String> = run {
        val text = norm + " " + normalize(group)
        (Categories.labels(group) + Categories.inferred(text) + Categories.bouquetsOf(text)).distinct()
    }
}

object M3uParser {
    private val attrRegex = Regex("""([\w-]+)="([^"]*)"""")

    /** معرّف القناة في قوائم iptv-org يحمل رمز الدولة، مثل: AlJazeera.qa@SD */
    private fun countryOf(tvgId: String?): String {
        val id = tvgId ?: return ""
        val tail = id.substringAfterLast('.', "").substringBefore('@')
        if (tail.length != 2 || !tail.all { it.isLetter() }) return ""
        val up = tail.uppercase()
        return if (up == "UK") "GB" else up
    }

    fun parse(text: String): List<Channel> {
        val result = ArrayList<Channel>()
        var name: String? = null
        var logo: String? = null
        var group = "أخرى"
        var country = ""
        var referrer: String? = null
        var userAgent: String? = null

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = attrRegex.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
                    logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                    group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "أخرى"
                    country = countryOf(attrs["tvg-id"])
                    val lastQuote = line.lastIndexOf('"')
                    val comma = line.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
                    name = if (comma >= 0) line.substring(comma + 1).trim() else null
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':')
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim().trim('"')
                    when (key) {
                        "http-referrer", "http-referer" -> referrer = value.ifBlank { null }
                        "http-user-agent" -> userAgent = value.ifBlank { null }
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val n = name
                    if (n != null && !group.contains("xxx", ignoreCase = true) &&
                        (line.startsWith("http://") || line.startsWith("https://"))
                    ) {
                        result.add(Channel(n.ifBlank { "قناة" }, line, logo, group, referrer, userAgent, country))
                    }
                    name = null
                    logo = null
                    group = "أخرى"
                    country = ""
                    referrer = null
                    userAgent = null
                }
            }
        }
        // إزالة التكرار: الرابط المكرر يسبب انهيار القوائم
        return result.distinctBy { it.url }
    }
}
