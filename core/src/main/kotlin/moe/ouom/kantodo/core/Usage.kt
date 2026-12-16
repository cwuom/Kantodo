package moe.ouom.kantodo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

enum class AppClass(private val key: Txt) {
    FUN(Txt.APPS_FUN), STUDY(Txt.APPS_STUDY), OTHER(Txt.APPS_OTHER);

    val label: String get() = key()
}

/**
 * 需要据此区分，否则会误判为应用已关闭。
 */
data class UseEvent(val at: Long, val kind: Kind, val app: String = "", val page: String = "") {
    enum class Kind { OPEN, CLOSE, SCREEN_OFF, SHUTDOWN, BOOT }
}

data class AppTime(val app: String, val seconds: Int)

data class UseDay(val day: LocalDate, val apps: List<AppTime>)

data class UseShare(val play: Int = 0, val study: Int = 0, val other: Int = 0) {
    val total: Int get() = play + study + other

    /** 娱乐占比，未使用手机为 null。 */
    val percent: Int? get() = if (total <= 0) null else (play * 100.0 / total).roundToInt()

    operator fun plus(o: UseShare) = UseShare(play + o.play, study + o.study, other + o.other)

    fun of(kind: AppClass): Int = when (kind) {
        AppClass.FUN -> play
        AppClass.STUDY -> study
        AppClass.OTHER -> other
    }
}

/** 娱乐超限的条件：占比达到 [percent] 且时长不少于 [floorMin] 分钟。 */
data class UseLimit(val percent: Int = 40, val floorMin: Int = 60)

data class AppShare(val app: String, val kind: AppClass, val seconds: Int)

data class DayUse(val day: LocalDate, val share: UseShare, val over: Boolean)

data class UseReport(val period: Period, val days: List<DayUse>, val apps: List<AppShare>, val share: UseShare) {
    private val byDay = days.associateBy { it.day }
    fun on(day: LocalDate): DayUse? = byDay[day]

    val overDays: Int get() = days.count { it.over }
}

object Usage {
    /** 单段连续使用的上限，更长的多半是漏记了熄屏。 */
    private const val LONGEST = 6 * 3600_000L

    /** 提醒之后，娱乐每增加此时长再提醒一次。 */
    const val STEP_SEC = 30 * 60

    /**
     * 熄屏、关机即停止；未正常关机的算到最后一条记录。[until] 是当前时间。
     */
    fun days(events: List<UseEvent>, until: Long, zone: ZoneId): Map<LocalDate, Map<String, Int>> {
        val ms = HashMap<LocalDate, HashMap<String, Long>>()
        // 只跟踪最后打开的应用，其他未关闭的记录多半是系统漏记
        val open = LinkedHashSet<String>()
        var since = 0L
        var last = 0L
        fun flush(at: Long) {
            val front = open.lastOrNull()?.substringBefore('\n')
            if (front != null && at > since) add(ms, front, since, minOf(at, since + LONGEST), zone)
            since = at
        }
        for (e in events.sortedBy { it.at }) {
            if (e.at > until) break
            val key = e.app + '\n' + e.page
            when (e.kind) {
                UseEvent.Kind.OPEN -> {
                    flush(e.at)
                    open.removeAll { it.substringBefore('\n') != e.app }
                    open.remove(key)
                    open.add(key)
                }
                UseEvent.Kind.CLOSE -> {
                    flush(e.at)
                    open.remove(key)
                }
                UseEvent.Kind.SCREEN_OFF, UseEvent.Kind.SHUTDOWN -> {
                    flush(e.at)
                    open.clear()
                }
                UseEvent.Kind.BOOT -> {
                    flush(minOf(e.at, last))
                    open.clear()
                    since = e.at
                }
            }
            last = e.at
        }
        flush(until)
        return ms.mapValues { (_, apps) -> apps.mapValues { ((it.value + 500) / 1000).toInt() }.filterValues { it > 0 } }.filterValues { it.isNotEmpty() }
    }

    /** 跨零点的时段按天拆分。 */
    private fun add(ms: HashMap<LocalDate, HashMap<String, Long>>, app: String, from: Long, to: Long, zone: ZoneId) {
        var a = from
        while (a < to) {
            val day = Instant.ofEpochMilli(a).atZone(zone).toLocalDate()
            val b = minOf(to, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            if (b <= a) break
            ms.getOrPut(day) { HashMap() }.merge(app, b - a, Long::plus)
            a = b
        }
    }

    fun share(apps: List<AppTime>, kind: (String) -> AppClass): UseShare {
        var play = 0
        var study = 0
        var other = 0
        for (a in apps) when (kind(a.app)) {
            AppClass.FUN -> play += a.seconds
            AppClass.STUDY -> study += a.seconds
            AppClass.OTHER -> other += a.seconds
        }
        return UseShare(play, study, other)
    }

    fun over(s: UseShare, limit: UseLimit): Boolean = s.play >= limit.floorMin * 60 && (s.percent ?: 0) >= limit.percent

    /** 是否需要提醒。[told] 是今天上次提醒时的娱乐秒数，未提醒为 null。 */
    fun warn(s: UseShare, limit: UseLimit, told: Int?): Boolean = over(s, limit) && (told == null || s.play - told >= STEP_SEC)

    fun report(all: List<UseDay>, period: Period, limit: UseLimit, kind: (String) -> AppClass): UseReport {
        val inside = all.filter { it.day in period }.sortedBy { it.day }
        val days = inside.map { d -> share(d.apps, kind).let { DayUse(d.day, it, over(it, limit)) } }.filter { it.share.total > 0 }
        val sums = HashMap<String, Int>()
        for (d in inside) for (a in d.apps) sums.merge(a.app, a.seconds, Int::plus)
        val apps = sums.map { AppShare(it.key, kind(it.key), it.value) }.sortedWith(compareByDescending<AppShare> { it.seconds }.thenBy { it.app })
        return UseReport(period, days, apps, days.fold(UseShare()) { a, b -> a + b.share })
    }

    fun span(seconds: Int): String = if (seconds < 60) (if (seconds <= 0) Txt.ZERO_MINUTES() else Txt.UNDER_A_MINUTE()) else Stats.span(seconds / 60)

    /** 提醒文案，[top] 是娱乐类应用的名称和秒数，从多到少。 */
    fun warning(s: UseShare, top: List<Pair<String, Int>>): Brief = Brief(
        Txt.FUN_WARNING(s.percent ?: 0),
        listOf(Txt.SENTENCE(clauses(Txt.SO_FAR(span(s.play)), *top.take(2).map { "${it.first} ${span(it.second)}" }.toTypedArray()))),
    )

    /** 晚间汇总里附带的一句，未超限为 null。 */
    fun evening(s: UseShare, limit: UseLimit): String? = if (over(s, limit)) Txt.FUN_EVENING(span(s.play), s.percent) else null
}

/** 应用分类。依次查内置表、按包名识别游戏、取应用自报的类别。用户的修改在外层优先。 */
object AppKinds {
    private val fun_ = setOf(
        "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite", "com.ss.android.ugc.live", "com.smile.gifmaker", "com.kuaishou.nebula",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "tv.danmaku.bili", "tv.danmaku.bilibilihd", "com.tencent.qqlive", "com.qiyi.video",
        "com.youku.phone", "com.hunantv.imgo.activity", "com.ss.android.article.video", "com.google.android.youtube", "com.netflix.mediaclient",
        "com.disney.disneyplus", "tv.twitch.android.app", "air.tv.douyu.android", "com.duowan.kiwi", "com.duowan.mobile",
        "com.sina.weibo", "com.xingin.xhs", "com.baidu.tieba", "com.zhihu.android", "com.douban.frodo", "com.hupu.games", "com.ss.android.article.news",
        "com.ss.android.article.lite", "com.netease.newsreader.activity", "com.tencent.news", "com.twitter.android", "com.instagram.android",
        "com.instagram.barcelona", "com.facebook.katana", "com.reddit.frontpage", "com.snapchat.android", "com.pinterest", "com.coolapk.market",
        "com.dragon.read", "com.qidian.QDReader", "com.kmxs.reader", "com.shuqi.controller", "com.kuaikan.comic", "com.tencent.qqcomic",
        "com.taptap", "com.max.xiaoheihe", "com.valvesoftware.android.steam.community", "com.tencent.lolm", "com.tencent.jkchess",
        "com.netease.onmyoji", "com.netease.dwrg", "com.netease.party", "com.netease.hyxd", "com.netease.sky", "com.roblox.client",
    )

    private val study = setOf(
        "com.openai.chatgpt", "com.anthropic.claude", "com.larus.nova", "com.deepseek.chat", "com.moonshot.kimichat", "com.aliyun.tongyi",
        "com.baidu.newapp", "com.tencent.hunyuan.app.chat", "com.google.android.apps.bard", "com.microsoft.copilot", "ai.perplexity.app.android",
        "com.iflytek.spark", "com.zhipuai.qingyan", "ai.x.grok", "com.quora.poe",
        "com.ichi2.anki", "com.duolingo", "com.eusoft.eudic", "com.eusoft.ting.en", "com.youdao.dict", "com.youdao.translator", "com.kingsoft",
        "com.jiongji.andriod.card", "cn.com.langeasy.LangEasyLexis", "com.shanbay.sentence", "com.maimemo.android.momo", "com.chaoxing.mobile",
        "com.netease.edu.ucmooc", "cn.xuexi.android", "com.tencent.edu", "org.coursera.android", "org.khanacademy.android", "com.baidu.homework",
        "com.fenbi.android.solar", "com.google.android.apps.translate", "com.tencent.weread", "com.amazon.kindle", "org.zotero.android",
        "com.alibaba.android.rimet", "com.ss.android.lark", "com.tencent.wework", "com.tencent.wemeet.app", "us.zoom.videomeetings", "com.microsoft.teams",
        "cn.wps.moffice_eng", "com.microsoft.office.word", "com.microsoft.office.excel", "com.microsoft.office.powerpoint", "com.microsoft.office.officehubrow",
        "com.microsoft.office.outlook", "com.google.android.apps.docs", "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.sheets",
        "com.google.android.apps.docs.editors.slides", "notion.id", "md.obsidian", "com.evernote", "com.yinxiang", "com.youdao.note", "com.mubu.app",
        "com.github.android", "com.termux", "com.adobe.reader", "com.intsig.camscanner",
    )

    /** 聊天应用。部分自报为社交，不能算娱乐。 */
    private val other = setOf(
        "com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim", "org.telegram.messenger", "com.whatsapp", "com.discord", "jp.naver.line.android",
        "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.android.mms", "com.eg.android.AlipayGphone",
    )

    /** 游戏厂商的包名前缀。 */
    private val games = listOf(
        "com.tencent.tmgp.", "com.mihoyo.", "com.hoyoverse.", "com.hypergryph.", "com.kurogame.", "com.papegames.", "com.supercell.", "com.riotgames.",
        "com.activision.", "com.ea.gp.", "com.ea.game.", "com.nintendo.", "com.mojang.", "com.epicgames.", "com.garena.", "com.playrix.", "com.king.",
        "com.bilibili.", "com.lilithgame", "com.yostar", "com.sunborn.",
    )

    /** [hint] 由系统报告的应用类别换算，没有为 null。 */
    fun of(app: String, hint: AppClass? = null): AppClass {
        if (app in fun_) return AppClass.FUN
        if (app in study) return AppClass.STUDY
        if (app in other) return AppClass.OTHER
        val low = app.lowercase()
        if (games.any { low.startsWith(it) } || ".game" in low || "games." in low || low.endsWith("game")) return AppClass.FUN
        return hint ?: AppClass.OTHER
    }
}
