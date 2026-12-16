package moe.ouom.kantodo.core

import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertTrue

/** 其他语言的常见说法拼成句子逐条核对。 */
class WorldMatrixTest {
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0)

    private class Case(val whens: Map<String, String?>, val clocks: Map<String, String>, val asks: List<String>, val tasks: List<String>, val orders: List<String>)

    private fun check(locale: String, c: Case) = ResWords.speaking(locale) {
        val bad = mutableListOf<String>()
        var n = 0
        for ((i, w) in c.whens.entries.withIndex()) for ((j, k) in c.clocks.entries.withIndex()) for ((a, ask) in c.asks.withIndex()) for (order in c.orders) {
            val task = c.tasks[(i + j + a) % c.tasks.size]
            val x = order.replace("{when}", w.key).replace("{time}", k.key).replace("{ask}", ask).replace("{task}", task).replace(Regex("\\s+"), " ").trim()
            val p = QuickAdd.parse(x, now)
            n++
            if (!p.title.equals(task, true) || p.time != LocalTime.parse(k.value) || p.repeat?.toRule() != w.value || p.date == null || p.durationMin != null) bad += "$x => ${p.title} | ${p.time} | ${p.repeat?.toRule()} ${p.durationMin ?: ""}"
        }
        assertTrue(bad.isEmpty(), "$locale ${bad.size} / $n 条\n" + bad.shuffled(java.util.Random(1)).take(40).sorted().joinToString("\n"))
    }

    private val daily = "FREQ=DAILY"
    private val workdays = "FREQ=DAILY;X-EXCEPT=REST"
    private val tuesday = "FREQ=WEEKLY;BYDAY=TU"
    private val monWed = "FREQ=WEEKLY;BYDAY=MO,WE"

    @Test
    fun english() = check("", Case(
        mapOf("every day" to daily, "every weekday" to workdays, "every Tuesday" to tuesday, "every Mon and Wed" to monWed, "tomorrow" to null, "on Friday" to null, "next Monday" to null),
        mapOf("at 3pm" to "15:00", "at 3 pm" to "15:00", "at 3:00 PM" to "15:00", "at 15:00" to "15:00", "at 5:30pm" to "17:30", "at 5 30 pm" to "17:30", "at 5:30 p.m." to "17:30", "at 7 in the morning" to "07:00", "at 8 in the evening" to "20:00", "at noon" to "12:00", "at 17:30" to "17:30"),
        listOf("", "remind me to", "please remind me to", "don't forget to", "I need to", "set a reminder to", "remember to"),
        listOf("eat", "call mom", "take the pills", "buy 2 tickets", "walk the dog"),
        listOf("{when} {time} {ask} {task}", "{ask} {task} {when} {time}", "{ask} {task} {time} {when}", "{when} {time}, {ask} {task}."),
    ))

    @Test
    fun spanish() = check("es", Case(
        mapOf("todos los días" to daily, "cada día" to daily, "todos los martes" to tuesday, "mañana" to null, "el viernes" to null, "el próximo lunes" to null),
        mapOf("a las 15:00" to "15:00", "a las 15 h" to "15:00", "a las 3 de la tarde" to "15:00", "a las 17:30" to "17:30", "a las 17 30" to "17:30", "a las 7 de la mañana" to "07:00", "a las 8 de la noche" to "20:00", "al mediodía" to "12:00"),
        listOf("", "recuérdame", "avísame para", "tengo que", "no olvidar", "por favor recuérdame"),
        listOf("comer", "llamar a Ana", "tomar las pastillas", "comprar 2 entradas"),
        listOf("{when} {time} {ask} {task}", "{ask} {task} {when} {time}", "{when} {time}, {ask} {task}"),
    ))

    @Test
    fun french() = check("fr", Case(
        mapOf("tous les jours" to daily, "chaque jour" to daily, "tous les mardis" to tuesday, "demain" to null, "vendredi" to null, "lundi prochain" to null),
        mapOf("à 15:00" to "15:00", "à 15h" to "15:00", "à 15 h" to "15:00", "à 17h30" to "17:30", "à 17 h 30" to "17:30", "à 7h du matin" to "07:00", "à 8 heures du soir" to "20:00", "à midi" to "12:00"),
        listOf("", "rappelle-moi de", "rappelle moi de", "je dois", "ne pas oublier de", "n'oublie pas de"),
        listOf("manger", "appeler Léa", "prendre les médicaments", "acheter 2 billets"),
        listOf("{when} {time} {ask} {task}", "{ask} {task} {when} {time}", "{when} {time}, {ask} {task}"),
    ))

    @Test
    fun german() = check("de", Case(
        mapOf("jeden Tag" to daily, "täglich" to daily, "jeden Dienstag" to tuesday, "morgen" to null, "am Freitag" to null, "nächsten Montag" to null),
        mapOf("um 15:00" to "15:00", "um 15 Uhr" to "15:00", "um 17:30" to "17:30", "um 17:30 Uhr" to "17:30", "um 17 Uhr 30" to "17:30", "um 7 Uhr morgens" to "07:00", "um 8 Uhr abends" to "20:00", "mittags" to "12:00"),
        listOf("", "erinnere mich an", "bitte erinnere mich an", "nicht vergessen:", "ich muss"),
        listOf("Essen", "Mama anrufen", "Tabletten nehmen", "2 Karten kaufen"),
        listOf("{when} {time} {ask} {task}", "{ask} {task} {when} {time}", "{when} {time}, {ask} {task}"),
    ))

    @Test
    fun portuguese() = check("pt-rBR", Case(
        mapOf("todos os dias" to daily, "todo dia" to daily, "toda terça" to tuesday, "amanhã" to null, "na sexta" to null, "na próxima segunda" to null),
        mapOf("às 15:00" to "15:00", "às 15h" to "15:00", "às 3 da tarde" to "15:00", "às 17h30" to "17:30", "às 17 h 30" to "17:30", "às 17:30" to "17:30", "às 7 da manhã" to "07:00", "às 8 da noite" to "20:00", "ao meio-dia" to "12:00"),
        listOf("", "me lembre de", "me lembra de", "lembre-me de", "preciso", "não esquecer de"),
        listOf("comer", "ligar para a mãe", "tomar os remédios", "comprar 2 ingressos"),
        listOf("{when} {time} {ask} {task}", "{ask} {task} {when} {time}", "{when} {time}, {ask} {task}"),
    ))

    @Test
    fun russian() = check("ru", Case(
        mapOf("каждый день" to daily, "ежедневно" to daily, "каждый вторник" to tuesday, "завтра" to null, "в пятницу" to null, "в следующий понедельник" to null),
        mapOf("в 15:00" to "15:00", "в 15 часов" to "15:00", "в 3 часа дня" to "15:00", "в 17:30" to "17:30", "в 17 30" to "17:30", "в 7 утра" to "07:00", "в 8 вечера" to "20:00", "в 8 часов вечера" to "20:00", "в полдень" to "12:00"),
        listOf("", "напомни", "напомни мне", "пожалуйста напомни", "мне нужно", "не забыть"),
        listOf("поесть", "позвонить маме", "выпить таблетки", "купить 2 билета"),
        listOf("{when} {time} {ask} {task}", "{ask} {task} {when} {time}", "{when} {time}, {ask} {task}"),
    ))

    @Test
    fun japanese() = check("ja", Case(
        mapOf("毎日" to daily, "平日" to workdays, "毎週火曜" to tuesday, "毎週火曜日" to tuesday, "毎週月・水" to monWed, "明日" to null, "金曜日" to null, "来週の月曜日" to null),
        mapOf("15時に" to "15:00", "15:00に" to "15:00", "午後3時に" to "15:00", "午後 3 時に" to "15:00", "17時30分に" to "17:30", "午後5時半に" to "17:30", "朝7時に" to "07:00", "夜8時に" to "20:00", "お昼の12時に" to "12:00"),
        listOf("", "と教えて", "とリマインドして", "を通知して", "って知らせて"),
        listOf("食事", "薬を飲む", "母に電話", "切符を2枚買う"),
        listOf("{when}{time}{task}{ask}", "{when} {time} {task}{ask}", "{when}の{time}{task}{ask}"),
    ))

    @Test
    fun korean() = check("ko", Case(
        mapOf("매일" to daily, "평일" to workdays, "매주 화요일" to tuesday, "매주 월·수" to monWed, "내일" to null, "금요일" to null, "다음 주 월요일" to null),
        mapOf("15시에" to "15:00", "15:00에" to "15:00", "오후 3시에" to "15:00", "오후 세 시에" to "15:00", "17시 30분에" to "17:30", "오후 5시 반에" to "17:30", "오후 5 시 30 분에" to "17:30", "아침 7시에" to "07:00", "밤 8시에" to "20:00", "정오에" to "12:00"),
        listOf("", "알려줘", "알려 줘", "알림"),
        listOf("식사", "약 먹기", "엄마에게 전화", "표 2장 사기"),
        listOf("{when} {time} {task} {ask}", "{when}, {time} {task} {ask}"),
    ))
}
