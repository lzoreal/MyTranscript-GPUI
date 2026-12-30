package com.myt.cover.feature.radio

import java.util.Locale

/** 电台筛选值的展示文案：ISO2 国家代码用中文地区名，语言原始英文名映射常见中文名并保留未知项回退。 */
object RadioFilterLabels {
    private val ZH: Locale = Locale.Builder().setLanguage("zh").setRegion("CN").build()

    private val LANGUAGE_ZH = mapOf(
        "english" to "英语",
        "american english" to "美式英语",
        "british english" to "英式英语",
        "spanish" to "西班牙语",
        "español mexico" to "墨西哥西班牙语",
        "castellano. español" to "卡斯蒂利亚西班牙语",
        "french" to "法语",
        "german" to "德语",
        "arabic" to "阿拉伯语",
        "chinese" to "中文",
        "mandarin" to "普通话",
        "cantonese" to "粤语",
        "russian" to "俄语",
        "portuguese" to "葡萄牙语",
        "brazilian portuguese" to "巴西葡萄牙语",
        "dutch" to "荷兰语",
        "italian" to "意大利语",
        "turkish" to "土耳其语",
        "swahili" to "斯瓦希里语",
        "hindi" to "印地语",
        "greek" to "希腊语",
        "romanian" to "罗马尼亚语",
        "serbian" to "塞尔维亚语",
        "tamil" to "泰米尔语",
        "indonesian" to "印尼语",
        "polish" to "波兰语",
        "croatian" to "克罗地亚语",
        "japanese" to "日语",
        "korean" to "韩语",
        "czech" to "捷克语",
        "swedish" to "瑞典语",
        "norwegian" to "挪威语",
        "danish" to "丹麦语",
        "finnish" to "芬兰语",
        "hungarian" to "匈牙利语",
        "ukrainian" to "乌克兰语",
        "bulgarian" to "保加利亚语",
        "hebrew" to "希伯来语",
        "persian" to "波斯语",
        "farsi" to "波斯语",
        "urdu" to "乌尔都语",
        "bengali" to "孟加拉语",
        "vietnamese" to "越南语",
        "thai" to "泰语",
        "malay" to "马来语",
        "tagalog" to "他加禄语",
        "filipino" to "菲律宾语",
        "catalan" to "加泰罗尼亚语",
        "basque" to "巴斯克语",
        "galician" to "加利西亚语",
        "slovak" to "斯洛伐克语",
        "slovenian" to "斯洛文尼亚语",
        "lithuanian" to "立陶宛语",
        "latvian" to "拉脱维亚语",
        "estonian" to "爱沙尼亚语",
        "icelandic" to "冰岛语",
        "albanian" to "阿尔巴尼亚语",
        "macedonian" to "马其顿语",
        "bosnian" to "波斯尼亚语",
        "georgian" to "格鲁吉亚语",
        "armenian" to "亚美尼亚语",
        "azerbaijani" to "阿塞拜疆语",
        "kazakh" to "哈萨克语",
        "afrikaans" to "南非荷兰语",
        "amharic" to "阿姆哈拉语",
        "somali" to "索马里语",
        "hausa" to "豪萨语",
        "yoruba" to "约鲁巴语",
        "igbo" to "伊博语",
        "zulu" to "祖鲁语",
        "xhosa" to "科萨语",
        "nepali" to "尼泊尔语",
        "sinhala" to "僧伽罗语",
        "khmer" to "高棉语",
        "lao" to "老挝语",
        "burmese" to "缅甸语",
        "mongolian" to "蒙古语",
        "tibetan" to "藏语",
        "uzbek" to "乌兹别克语",
        "tajik" to "塔吉克语",
        "turkmen" to "土库曼语",
        "kyrgyz" to "吉尔吉斯语",
        "pashto" to "普什图语",
        "kurdish" to "库尔德语",
        "maltese" to "马耳他语",
        "luxembourgish" to "卢森堡语",
        "irish" to "爱尔兰语",
        "welsh" to "威尔士语",
        "scottish gaelic" to "苏格兰盖尔语",
        "esperanto" to "世界语",
        "latin" to "拉丁语",
    )

    fun country(raw: String): String {
        val code = raw.trim().uppercase(Locale.ROOT)
        if (code.isEmpty()) return "全部"
        val label = runCatching {
            Locale.Builder().setRegion(code).build().getDisplayCountry(ZH)
        }.getOrNull().orEmpty().trim()
        return label.ifBlank { code }
    }

    fun language(raw: String): String {
        val key = raw.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return "全部"
        LANGUAGE_ZH[key]?.let { return it }
        val cleaned = raw.trim()
        return cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }
}
