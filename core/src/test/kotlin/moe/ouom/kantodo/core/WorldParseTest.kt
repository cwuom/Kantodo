package moe.ouom.kantodo.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class WorldParseTest {
    /** 星期二。 */
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0)

    /** 标题 | 日期 时间 | 时长 | 重复 | 提醒。 */
    private fun line(x: String): String = QuickAdd.parse(x, now).let { p ->
        listOf(
            p.title, listOfNotNull(p.date?.let { "${it.monthValue}/${it.dayOfMonth}" + if (it.year != 2026) "/${it.year}" else "" }, p.time).joinToString(" "),
            p.durationMin?.toString().orEmpty(), p.repeat?.toRule().orEmpty().replace("FREQ=", "").replace("BYDAY=", "").replace("BYMONTHDAY=", "D").replace("INTERVAL=", "N"),
            listOfNotNull(
                p.alerts?.joinToString(",")?.ifEmpty { "none" }, "must".takeIf { p.must }, p.priority.takeIf { it != Priority.NONE }, "due".takeIf { p.deadline }, p.tags.joinToString(" ") { "#$it" }.ifEmpty { null },
            ).joinToString(" "),
        ).joinToString(" | ").trim(' ', '|')
    }

    private fun check(locale: String, vararg cases: Pair<String, String>) = ResWords.speaking(locale) {
        assertEquals(cases.joinToString("\n") { (x, want) -> "$x => $want" }, cases.joinToString("\n") { (x, _) -> "$x => ${line(x)}" })
    }

    /** README 里的例子。 */
    @Test
    fun readme() {
        fun times(x: String) = Draft(x).resolveAll(now, null).mapNotNull { it.time }.joinToString(" ")
        check(
            "zh-rCN",
            "每天下午五点 30 叫我吃饭" to "吃饭 | 12/15 17:30 |  | DAILY",
            "每隔三天晚上8点 背单词 30分钟 提前10分钟提醒 #英语" to "背单词 | 12/15 20:00 | 30 | DAILY;N3 | 10 #英语",
        )
        check(
            "",
            "remind me to call mom every Friday at 6pm" to "call mom | 12/18 18:00 |  | WEEKLY;FR",
            "water the plants every 3 days at 8pm for 15 min #home" to "water the plants | 12/15 20:00 | 15 | DAILY;N3 | #home",
        )
        check("ja", "毎週月曜 19時 ジム 1時間" to "ジム | 12/21 19:00 | 60 | WEEKLY;MO")
        ResWords.speaking("zh-rCN") { assertEquals("吃药 07:00 19:00", "早上七点和晚上七点提醒我吃药".let { Draft(it).parse(now, null).title + " " + times(it) }) }
        ResWords.speaking("") { assertEquals("take vitamins 08:00 20:00", "take vitamins at 8am and 8pm".let { Draft(it).parse(now, null).title + " " + times(it) }) }
    }

    @Test
    fun english() = check(
        "",
        "Run every Mon, Wed, Fri at 8pm" to "Run | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "Review PR tomorrow 3pm" to "Review PR | 12/16 15:00",
        "Call mom tonight" to "Call mom | 12/15 20:00",
        "remind me to take pills every day at 9am and 9pm" to "take pills | 12/16 09:00 |  | DAILY",
        "Dentist next Tuesday 14:30 for 45 min" to "Dentist | 12/22 14:30 | 45",
        "Team sync Monday 9-10am" to "Team sync | 12/21 09:00 | 60",
        "Workshop Friday from 9 to 5pm" to "Workshop | 12/18 09:00 | 480",
        "Pay rent on the 1st of every month" to "Pay rent | 1/1/2027 |  | MONTHLY;D1",
        "Submit report by Friday 5pm !high" to "Submit report | 12/18 17:00 |  |  | HIGH due",
        "Drink water every 2 hours from 9:00 to 18:00" to "Drink water | 12/15 11:00 |  | HOURLY;N2;X-TO=1800",
        "Standup every weekday 9:30am, remind 10 min before" to "Standup | 12/16 09:30 |  | DAILY;X-EXCEPT=REST | 10",
        "Read before bed for 30 min" to "Read | 12/15 22:30 | 30",
        "Flight Dec 20 at 7am, remind the evening before and 3 hours before" to "Flight | 12/20 07:00 |  |  | -1,180",
        "Gym tomorrow morning 1.5 hours" to "Gym | 12/16 08:00 | 90",
        "Board games the last Friday of every month 7pm" to "Board games | 12/25 19:00 |  | MONTHLY;-1FR",
        "Water plants every 3 days" to "Water plants | 12/15 |  | DAILY;N3",
        "Yoga on Tuesdays and Thursdays 6pm" to "Yoga | 12/15 18:00 |  | WEEKLY;TU,TH",
        "Trash every other Wednesday" to "Trash | 12/16 |  | WEEKLY;N2;WE",
        "Meditate every morning until Dec 31" to "Meditate | 12/16 08:00 |  | DAILY;UNTIL=20261231",
        "Course 12/20 2:30pm" to "Course | 12/20 14:30",
        "Buy milk" to "Buy milk",
        "Read 20 pages" to "Read 20 pages",
        "Watch Friday the 13th" to "Watch the 13th | 12/18",
        "Check oven in 20 minutes" to "Check oven | 12/15 10:20",
        "Renew passport in 2 weeks" to "Renew passport | 12/29",
        "Dinner at 7 12 guests" to "Dinner 12 guests | 12/15 19:00",
        "Plank at 8 30 seconds" to "Plank 30 seconds | 12/15 20:00",
        "Lunch with Ana at noon" to "Lunch with Ana | 12/15 12:00",
        "Pills every day, only on workdays" to "Pills | 12/15 |  | DAILY;X-EXCEPT=REST",
        "Swim every Monday except holidays" to "Swim | 12/21 |  | WEEKLY;MO;X-EXCEPT=HOLIDAY",
        "Essay tomorrow no reminder #school" to "Essay | 12/16 |  |  | none #school",
        "30 min walk after lunch" to "walk | 12/15 13:00 | 30",
        "Clean the house this weekend" to "Clean the house | 12/19",
        "Every day at 3pm remind me to eat" to "eat | 12/15 15:00 |  | DAILY",
        "Remind me to eat at 5 30 pm every day" to "eat | 12/15 17:30 |  | DAILY",
        "every day at 5:30 PM, please remind me to eat." to "eat | 12/15 17:30 |  | DAILY",
        "Wake me up at 7 tomorrow" to "Wake me up | 12/16 07:00",
        "set a reminder to call Ana tomorrow at 4 pm" to "call Ana | 12/16 16:00",
    )

    @Test
    fun spanish() = check(
        "es",
        "Correr lun, mié y vie 20:00" to "Correr | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "Dentista mañana a las 16:30" to "Dentista | 12/16 16:30",
        "Comprar pan mañana por la mañana" to "Comprar pan | 12/16 08:00",
        "Reunión el próximo lunes a las 9 de la mañana" to "Reunión | 12/21 09:00",
        "Pagar alquiler el día 1 de cada mes" to "Pagar alquiler | 1/1/2027 |  | MONTHLY;D1",
        "Yoga todos los martes a las 7 de la tarde" to "Yoga | 12/15 19:00 |  | WEEKLY;TU",
        "Beber agua cada 2 horas" to "Beber agua | 12/15 11:00 |  | HOURLY;N2",
        "Entregar informe para el viernes" to "Entregar informe | 12/18 |  |  | due",
        "Leer 30 min antes de dormir" to "Leer | 12/15 22:30 | 30",
        "Vuelo 20 de diciembre a las 7:00, avisar 3 horas antes" to "Vuelo | 12/20 07:00 |  |  | 180",
        "Llamar a Ana en 2 horas" to "Llamar a Ana | 12/15 12:00",
        "Limpiar este fin de semana" to "Limpiar | 12/19",
        "Todos los días a las 3 de la tarde recuérdame comer" to "comer | 12/15 15:00 |  | DAILY",
        "Recuérdame comer todos los días a las 17 30" to "comer | 12/15 17:30 |  | DAILY",
    )

    @Test
    fun french() = check(
        "fr",
        "Courir lun., mer., ven. à 20:00" to "Courir | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "Dentiste demain à 14h30" to "Dentiste | 12/16 14:30",
        "Réunion lundi 9h-10h30" to "Réunion | 12/21 09:00 | 90",
        "Payer le loyer le 1er de chaque mois" to "Payer le loyer | 1/1/2027 |  | MONTHLY;D1",
        "Piscine tous les mardis à 19h" to "Piscine | 12/15 19:00 |  | WEEKLY;TU",
        "Rendre le dossier avant vendredi" to "Rendre le dossier | 12/18 |  |  | due",
        "Lire 30 min ce soir" to "Lire | 12/15 20:00 | 30",
        "Boire de l'eau toutes les 2 heures" to "Boire de l'eau | 12/15 11:00 |  | HOURLY;N2",
        "Vol le 20 décembre à 7h, rappeler 3 h avant" to "Vol | 12/20 07:00 |  |  | 180",
        "Réviser 1h30 après-demain" to "Réviser | 12/17 | 90",
        "Appeler Léa dans une heure" to "Appeler Léa | 12/15 11:00",
        "Rappelle-moi de manger tous les jours à 15h" to "manger | 12/15 15:00 |  | DAILY",
        "Tous les jours à 17 h 30 rappelle-moi de manger" to "manger | 12/15 17:30 |  | DAILY",
    )

    @Test
    fun german() = check(
        "de",
        "Mo, Mi, Fr um 20 Uhr laufen" to "laufen | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "Zahnarzt morgen um 14:30" to "Zahnarzt | 12/16 14:30",
        "Besprechung am Montag von 9 bis 10 Uhr" to "Besprechung | 12/21 09:00 | 60",
        "Miete am 1. jedes Monats überweisen" to "Miete überweisen | 1/1/2027 |  | MONTHLY;D1",
        "Schwimmen jeden Dienstag 19 Uhr" to "Schwimmen | 12/15 19:00 |  | WEEKLY;TU",
        "Bericht bis Freitag abgeben" to "Bericht abgeben | 12/18 |  |  | due",
        "Müll montags rausbringen" to "Müll rausbringen | 12/21 |  | WEEKLY;MO",
        "Alle 2 Stunden Wasser trinken" to "Wasser trinken | 12/15 11:00 |  | HOURLY;N2",
        "Flug am 20.12. um 7 Uhr, 3 Stunden vorher erinnern" to "Flug | 12/20 07:00 |  |  | 180",
        "Übermorgen halb 9 Arzt" to "Arzt | 12/17 08:30",
        "Heute Abend 30 Minuten lesen" to "lesen | 12/15 20:00 | 30",
        "Morgen früh einkaufen" to "einkaufen | 12/16 08:00",
        "So schnell wie möglich antworten" to "So schnell wie möglich antworten",
        "Erinnere mich jeden Tag um 15 Uhr ans Essen" to "Essen | 12/15 15:00 |  | DAILY",
        "Jeden Tag um 17 Uhr 30 erinnere mich ans Essen" to "Essen | 12/15 17:30 |  | DAILY",
    )

    @Test
    fun portuguese() = check(
        "pt-rBR",
        "Correr seg., qua. e sex. às 20h" to "Correr | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "Dentista amanhã às 14h30" to "Dentista | 12/16 14:30",
        "Reunião na segunda-feira das 9h às 10h30" to "Reunião | 12/21 09:00 | 90",
        "Pagar aluguel todo dia 5" to "Pagar aluguel | 1/5/2027 |  | MONTHLY;D5",
        "Natação toda terça às 19h" to "Natação | 12/15 19:00 |  | WEEKLY;TU",
        "Entregar relatório até sexta" to "Entregar relatório | 12/18 |  |  | due",
        "Beber água a cada 2 horas" to "Beber água | 12/15 11:00 |  | HOURLY;N2",
        "Ler 30 min hoje à noite" to "Ler | 12/15 20:00 | 30",
        "Voo 20 de dezembro às 7h, lembrar 3 horas antes" to "Voo | 12/20 07:00 |  |  | 180",
        "Comprar pão amanhã de manhã" to "Comprar pão | 12/16 08:00",
        "Me lembre de comer todos os dias às 15h" to "comer | 12/15 15:00 |  | DAILY",
        "Todos os dias às 17 h 30 me lembra de comer" to "comer | 12/15 17:30 |  | DAILY",
    )

    @Test
    fun russian() = check(
        "ru",
        "Бег по пн, ср, пт в 20:00" to "Бег | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "Стоматолог завтра в 14:30" to "Стоматолог | 12/16 14:30",
        "Встреча в понедельник с 9 до 10:30" to "Встреча | 12/21 09:00 | 90",
        "Бассейн каждый вторник в 19:00" to "Бассейн | 12/15 19:00 |  | WEEKLY;TU",
        "Сдать отчёт до пятницы" to "Сдать отчёт | 12/18 |  |  | due",
        "Пить воду каждые 2 часа" to "Пить воду | 12/15 11:00 |  | HOURLY;N2",
        "Читать 30 мин сегодня вечером" to "Читать | 12/15 20:00 | 30",
        "Рейс 20 декабря в 7:00, напомнить за 3 часа" to "Рейс | 12/20 07:00 |  |  | 180",
        "Позвонить маме через час" to "Позвонить маме | 12/15 11:00",
        "Купить хлеб завтра утром" to "Купить хлеб | 12/16 08:00",
        "Напомни мне поесть каждый день в 15:00" to "поесть | 12/15 15:00 |  | DAILY",
        "Каждый день в 17 30 напомни поесть" to "поесть | 12/15 17:30 |  | DAILY",
        "Зарядка по будням в 8 утра" to "Зарядка | 12/16 08:00 |  | DAILY;X-EXCEPT=REST",
    )

    @Test
    fun japanese() = check(
        "ja",
        "毎週月水金 20:00 ランニング" to "ランニング | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "明日15時に歯医者" to "歯医者 | 12/16 15:00",
        "来週の月曜 午前9時から10時半 会議" to "会議 | 12/21 09:00 | 90",
        "毎月1日に家賃を払う" to "家賃を払う | 1/1/2027 |  | MONTHLY;D1",
        "毎週火曜 19時 ヨガ" to "ヨガ | 12/15 19:00 |  | WEEKLY;TU",
        "金曜までにレポート提出" to "レポート提出 | 12/18 |  |  | due",
        "2時間ごとに水を飲む" to "水を飲む | 12/15 11:00 |  | HOURLY;N2",
        "今夜30分読書" to "読書 | 12/15 20:00 | 30",
        "12月20日 7時 フライト 3時間前に通知" to "フライト | 12/20 07:00 |  |  | 180",
        "平日 朝8時 朝会" to "朝会 | 12/16 08:00 |  | DAILY;X-EXCEPT=REST",
        "明日の朝 パンを買う" to "パンを買う | 12/16 08:00",
        "30分後にオーブン確認" to "オーブン確認 | 12/15 10:30",
        "毎日15時にご飯を食べるのをリマインドして" to "ご飯を食べる | 12/15 15:00 |  | DAILY",
        "毎日 午後 5 時 30 分 に ご飯 と教えて" to "ご飯 | 12/15 17:30 |  | DAILY",
    )

    @Test
    fun korean() = check(
        "ko",
        "매주 월수금 저녁 8시 러닝" to "러닝 | 12/16 20:00 |  | WEEKLY;MO,WE,FR",
        "내일 오후 3시 치과" to "치과 | 12/16 15:00",
        "다음 주 월요일 9시부터 10시 30분까지 회의" to "회의 | 12/21 09:00 | 90",
        "매월 1일 월세 보내기" to "월세 보내기 | 1/1/2027 |  | MONTHLY;D1",
        "매주 화요일 오후 7시 요가" to "요가 | 12/15 19:00 |  | WEEKLY;TU",
        "금요일까지 보고서 제출" to "보고서 제출 | 12/18 |  |  | due",
        "2시간마다 물 마시기" to "물 마시기 | 12/15 11:00 |  | HOURLY;N2",
        "오늘 밤 30분 독서" to "독서 | 12/15 20:00 | 30",
        "12월 20일 오전 7시 비행기 3시간 전 알림" to "비행기 | 12/20 07:00 |  |  | 180",
        "평일 아침 8시 회의" to "회의 | 12/16 08:00 |  | DAILY;X-EXCEPT=REST",
        "30분 후 오븐 확인" to "오븐 확인 | 12/15 10:30",
        "매일 오후 3시에 밥 먹기 알려줘" to "밥 먹기 | 12/15 15:00 |  | DAILY",
        "매일 오후 5 시 30 분에 밥 먹으라고 알려줘" to "밥 먹기 | 12/15 17:30 |  | DAILY",
    )
}
