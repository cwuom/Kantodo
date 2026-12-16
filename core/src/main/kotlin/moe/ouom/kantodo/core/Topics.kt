package moe.ouom.kantodo.core

/** 按标题猜事情的类型。[cjk] 直接匹配，[words] 是去掉变音符号后的拼音文字，匹配整词。 */
internal class Topic(cjk: String, words: String = "(?!)") {
    private val direct = Regex(cjk)
    private val whole = Regex("(?<![\\p{L}\\d])(?:${words.replace(" ", "\\s+")})(?![\\p{L}\\d])")

    operator fun contains(title: String): Boolean =
        direct.containsMatchIn(title.lowercase()) || direct.containsMatchIn(Parser.normalize(title)) || whole.containsMatchIn(String(CharArray(title.length) { Tongue.fold(title[it]) }))

    companion object {
        val FLIGHT = Topic(
            "航班|飞机|登机|机场|出国|值机|飛行機|フライト|空港|搭乗|비행기|항공편|공항|탑승",
            "flights?|airport|boarding|vuelos?|aeropuerto|avion|aeroport|vol|flug|flughafen|abflug|voos?|aviao|aeroporto|рейс|самолет|аэропорт|вылет",
        )
        val TRAIN = Topic(
            "高铁|火车|动车|赶车|车站|大巴|出发|出差|旅行|旅游|新幹線|出張|夜行バス|기차|ktx|열차|출장|여행|고속버스",
            "trains? (?:to|at|from|home)|catch (?:the|a) (?:train|bus)|(?:business|road) trip|trip to|viaje|tren|tgv|gare|voyage|(?:train|bus) (?:pour|de|a)|zug|bahnhof|reise|abfahrt|trem|onibus|viagem|rodoviaria|поезд|вокзал|поездка|командировка|автобус",
        )
        val EXAM = Topic(
            "考试|期中|期末|月考|笔试|面试|答辩|比赛|复试|四级|六级|考研|高考|中考|体检|試験|面接|検定|受験|健康診断|시험|면접|건강검진|수능",
            "exams?|midterms?|quiz|interview|check-?up|examen(?:es)?|entrevista|examens?|entretien|concours|prufung|klausur|vorstellungsgesprach|provas?|vestibular|экзамен|зачет|собеседование|контрольная",
        )
        val DEADLINE = Topic(
            "交(?!流|友|通|谈|往|换|接)|提交|上交|截止|ddl|deadline|到期|还款|还花呗|还信用卡|缴费|续费|报名|作业|论文|投稿|締め?切り?|〆切|提出|支払い|家賃|宿題|課題|レポート|마감|제출|납부|월세|숙제|과제|보고서",
            "due|submit|(?:hand|turn) in|pay|rent|bills?|invoice|homework|assignment|essay|renew|entregar|entrega|pagar|facturas?|alquiler|deberes|rendre|remettre|payer|factures?|loyer|devoirs|abgabe|abgeben|einreichen|miete|rechnung|hausaufgaben?|bezahlen|aluguel|boletos?|faturas?|licao de casa|сдать|сдача|оплатить|дедлайн|аренда|домашка|домашнее задание",
        )
        val APPOINTMENT = Topic(
            "医院|门诊|挂号|看病|看牙|复诊|约了|约会|见面|聚餐|聚会|电影|演出|演唱会|生日|接人|接孩子|接机|病院|歯医者|診察|予約|誕生日|飲み会|映画|ライブ|デート|お迎え|병원|치과|진료|예약|생일|영화|콘서트|데이트|약속|모임",
            "doctor|dentist|hospital|clinic|appointment|(?:dinner|lunch|coffee) with|party|movie|concert|birthday|pick up (?:the )?(?:kids?|children)|medico|dentista|cita|cena con|fiesta|cumpleanos|concierto|cine|medecin|dentiste|rendez-vous|rdv|anniversaire|cinema|fete|arzt|zahnarzt|termin|krankenhaus|geburtstag|konzert|kino|verabredung|consulta|festa|aniversario|врач|стоматолог|больница|прием|день рождения|концерт|кино|свидание|вечеринка",
        )
        val MEETING = Topic(
            "开会|会议|例会|周会|组会|班会|早会|晚会|讲座|直播|上课|网课|[\\u4e00-\\u9fff]课(?:$|\\s)|培训|汇报|电话会|会議|ミーティング|打ち合わせ|授業|講義|セミナー|朝会|定例|회의|미팅|수업|강의|세미나",
            "meetings?|stand-?up|sync|class|lecture|seminar|webinar|call with|conference|reunion|clase|conferencia|llamada|cours|visio|besprechung|sitzung|vorlesung|kurs|unterricht|reuniao|aula|palestra|встреча|совещание|созвон|лекция|урок|занятие",
        )
        val QUICK = Topic(
            "起床|睡觉|喝水|吃药|休息|站起来|活动一下|眼药水|打卡|关火|取快递|起きる|寝る|就寝|水を飲|薬を飲|服薬|ストレッチ|休憩|기상|취침|물 ?마시|약 ?먹|스트레칭|휴식",
            "wake (?:me )?up|get up|sleep|go to (?:bed|sleep)|(?:drink )?water|(?:take )?(?:my |the )?(?:pills?|meds|medicine|vitamins?)|stretch|stand up|despertar(?:me|se)?|dormir|agua|medicinas?|pastillas?|estirar|me lever|de l'eau|medicaments?|s'etirer|aufstehen|schlafen|wasser|tabletten|medikamente?|dehnen|acordar|remedios?|alongar|проснуться|спать|воду|таблетки|лекарство|размяться",
        )

        /** 休息日一般不做的。 */
        val WORK = Topic(
            "上班|下班|打卡|通勤|地铁|班车|站会|早会|晨会|日报|上学|上课|早自习|晚自习|早读|早八|食堂|出勤|退勤|通学|朝会|日報|授業|출근|퇴근|등교|조회|수업",
            "(?:go to|leave for|leave|off) work|commut(?:e|ing)|clock (?:in|out)|stand-?up|daily report|school|class(?:es)?|ir al trabajo|fichar|escuela|clases?|aller au travail|pointer|ecole|cours|zur arbeit|stempeln|schule|unterricht|ir ao trabalho|bater ponto|escola|aula|на работу|в школу|уроки|планерка",
        )
        val ROUTINE = Topic(
            "[\\u4e00-\\u9fff]课(?:$|\\s)|例会|周会|组会|班会|周报|值班|实验课|会議|定例|週報|회의|주간 ?보고",
            "weekly (?:meeting|report|sync|review)|meeting|reunion|besprechung|wochenbericht|reuniao|совещание",
        )
        val PAYMENT = Topic(
            "还款|信用卡|花呗|白条|房租|房贷|车贷|贷款|缴费|物业费|社保|家賃|ローン|カード代|公共料金|保険料|振込|월세|대출|카드값|공과금|보험료|관리비",
            "rent|mortgage|loan|credit card|bills?|insurance|alquiler|hipoteca|prestamo|tarjeta|facturas?|seguro|loyer|credit|pret|factures?|assurance|miete|kredit|rechnung(?:en)?|versicherung|aluguel|emprestimo|cartao|boletos?|faturas?|аренд[ау]|ипотек[ау]|кредит|коммуналк[ау]|страховк[ау]",
        )
    }
}
