# 通知的文字，由 guard.sh 读入。say <哪一条> [参数…] 设好标题 T 和内容 B。
# 内容会放进单引号里执行，撇号一律用 ’，不要出现 ' " $ ` \。

# 应用里单独选过语言就用它，否则跟随系统
lang() {
  l=$(cmd locale get-app-locales "$APP" 2>/dev/null | sed -n 's/.*\[\([A-Za-z0-9-]*\).*\].*/\1/p')
  [ -n "$l" ] || l=$(getprop persist.sys.locale)
  [ -n "$l" ] || l=$(getprop ro.product.locale)
  case $l in
    zh*Hant*|zh-TW*|zh-HK*|zh-MO*) echo tw;;
    zh*|ja*|ko*|es*|fr*|de*|pt*|ru*) echo "${l%%-*}";;
    *) echo en;;
  esac
}

say() {
  k=$(lang).$1; shift
  case $k in
    zh.warn) T="$1 秒后锁屏" B='已经用了一段时间，放下手机歇一会儿。';;
    zh.late) T="$1 秒后锁屏" B='已经过了睡觉时间，放下手机睡吧。';;
    zh.used_up) T='今晚关不掉' B="七天里最多强制关 $1 晚，已经用完了。";;
    zh.skipped) T='今晚不灰了' B="明晚 $1 照常。七天里还能再关 $2 晚。";;
    zh.eased) T='睡眠时段修改已记下' B="这一晚仍按 $1 到 $2 执行，之后生效。";;
    zh.soon) T="$1 分钟后该睡觉了" B="把手头的事收个尾。$2 屏幕会变灰，$3 恢复。";;
    zh.bed) T='该睡觉了' B="屏幕已变灰，$1 恢复，期间无法关闭。继续用手机会反复锁屏。";;
    zh.gray) T='屏幕已变灰' B="该放下手机了。约 $1 分钟后自动恢复，期间无法关闭。";;
    zh.morning) T='早上好' B='屏幕已恢复彩色。';;
    zh.back) T='屏幕已恢复彩色' B='这一轮坚持下来了。';;

    tw.warn) T="$1 秒後鎖定螢幕" B='已經用了一段時間，放下手機休息一下。';;
    tw.late) T="$1 秒後鎖定螢幕" B='已經過了睡覺時間，放下手機睡吧。';;
    tw.used_up) T='今晚關不掉' B="七天內最多強制關 $1 晚，已經用完了。";;
    tw.skipped) T='今晚不變灰了' B="明晚 $1 照常。七天內還能再關 $2 晚。";;
    tw.eased) T='睡眠時段修改已記下' B="這一晚仍按 $1 到 $2 執行，之後生效。";;
    tw.soon) T="$1 分鐘後該睡覺了" B="把手邊的事收個尾。$2 螢幕會變灰，$3 恢復。";;
    tw.bed) T='該睡覺了' B="螢幕已變灰，$1 恢復，期間無法關閉。繼續用手機會反覆鎖定螢幕。";;
    tw.gray) T='螢幕已變灰' B="該放下手機了。約 $1 分鐘後自動恢復，期間無法關閉。";;
    tw.morning) T='早安' B='螢幕已恢復彩色。';;
    tw.back) T='螢幕已恢復彩色' B='這一輪堅持下來了。';;

    ja.warn) T="$1秒後に画面をロックします" B='しばらく使っています。スマホを置いてひと休みしましょう。';;
    ja.late) T="$1秒後に画面をロックします" B='就寝時刻を過ぎています。スマホを置いて寝ましょう。';;
    ja.used_up) T='今夜は解除できません' B="7日間で解除できるのは$1晩までです。もう使い切りました。";;
    ja.skipped) T='今夜はグレーになりません' B="明晩は$1から通常どおりです。7日間であと$2晩解除できます。";;
    ja.eased) T='睡眠時間の変更を記録しました' B="今夜は$1〜$2のまま、そのあと反映されます。";;
    ja.soon) T="あと$1分で就寝時刻です" B="そろそろ切り上げましょう。$2に画面がグレーになり、$3に戻ります。";;
    ja.bed) T='寝る時間です' B="画面がグレーになりました。$1に戻ります。それまで解除できません。使い続けると繰り返しロックされます。";;
    ja.gray) T='画面がグレーになりました' B="スマホを置きましょう。約$1分で自動的に戻ります。それまで解除できません。";;
    ja.morning) T='おはようございます' B='画面の色が戻りました。';;
    ja.back) T='画面の色が戻りました' B='今回も最後までやり切りました。';;

    ko.warn) T="$1초 후 화면이 잠겨요" B='한동안 사용했어요. 휴대폰을 내려놓고 잠시 쉬세요.';;
    ko.late) T="$1초 후 화면이 잠겨요" B='취침 시간이 지났어요. 휴대폰을 내려놓고 주무세요.';;
    ko.used_up) T='오늘 밤은 끌 수 없어요' B="7일 동안 최대 $1번까지만 끌 수 있고, 이미 다 썼어요.";;
    ko.skipped) T='오늘 밤은 회색으로 바뀌지 않아요' B="내일 밤은 $1에 평소대로예요. 7일 동안 $2번 더 끌 수 있어요.";;
    ko.eased) T='수면 시간 변경을 기록했어요' B="오늘 밤은 그대로 $1~$2이고, 그다음부터 적용돼요.";;
    ko.soon) T="$1분 후 잘 시간이에요" B="하던 일을 마무리하세요. $2에 화면이 회색으로 바뀌고 $3에 돌아와요.";;
    ko.bed) T='잘 시간이에요' B="화면이 회색으로 바뀌었어요. $1에 돌아오고, 그 전에는 끌 수 없어요. 계속 쓰면 화면이 반복해서 잠겨요.";;
    ko.gray) T='화면이 회색으로 바뀌었어요' B="휴대폰을 내려놓을 시간이에요. 약 $1분 후 돌아오고, 그 전에는 끌 수 없어요.";;
    ko.morning) T='좋은 아침이에요' B='화면 색이 돌아왔어요.';;
    ko.back) T='화면 색이 돌아왔어요' B='이번에도 끝까지 해냈어요.';;

    es.warn) T="La pantalla se bloquea en $1 s" B='Llevas un rato con el móvil. Déjalo y descansa.';;
    es.late) T="La pantalla se bloquea en $1 s" B='Ya pasó tu hora de dormir. Deja el móvil y duerme.';;
    es.used_up) T='Esta noche no se puede desactivar' B="Como máximo $1 noches cada siete días, y ya están usadas.";;
    es.skipped) T='Esta noche no habrá pantalla gris' B="Mañana a las $1, como siempre. Noches que te quedan en siete días: $2.";;
    es.eased) T='Cambio de horario guardado' B="Esta noche sigue de $1 a $2. Después se aplica el cambio.";;
    es.soon) T="Hora de dormir en $1 min" B="Ve terminando. A las $2 la pantalla se pone gris y vuelve a las $3.";;
    es.bed) T='Hora de dormir' B="La pantalla está en gris hasta las $1 y no se puede desactivar. Si sigues con el móvil, se bloqueará una y otra vez.";;
    es.gray) T='Pantalla en gris' B="Deja el móvil. Vuelve sola en unos $1 min y no se puede desactivar antes.";;
    es.morning) T='Buenos días' B='La pantalla vuelve a tener color.';;
    es.back) T='La pantalla vuelve a tener color' B='Has aguantado hasta el final.';;

    fr.warn) T="Verrouillage dans $1 s" B='Tu es sur ton téléphone depuis un moment. Pose-le et souffle un peu.';;
    fr.late) T="Verrouillage dans $1 s" B='L’heure du coucher est passée. Pose ton téléphone et va dormir.';;
    fr.used_up) T='Impossible de désactiver ce soir' B="Maximum $1 nuits sur sept jours, et elles sont déjà utilisées.";;
    fr.skipped) T='Pas d’écran gris ce soir' B="Demain à $1, comme d’habitude. Nuits restantes sur sept jours : $2.";;
    fr.eased) T='Changement d’horaire enregistré' B="Cette nuit reste de $1 à $2. Le changement s’applique ensuite.";;
    fr.soon) T="Au lit dans $1 min" B="Termine ce que tu fais. L’écran passe en gris à $2 et redevient normal à $3.";;
    fr.bed) T='C’est l’heure de dormir' B="L’écran est gris jusqu’à $1, impossible de le désactiver. Si tu continues, il se verrouillera encore et encore.";;
    fr.gray) T='Écran en gris' B="Pose ton téléphone. Retour automatique dans environ $1 min, impossible à désactiver avant.";;
    fr.morning) T='Bonjour' B='L’écran a retrouvé ses couleurs.';;
    fr.back) T='L’écran a retrouvé ses couleurs' B='Tu as tenu jusqu’au bout.';;

    de.warn) T="Bildschirmsperre in $1 s" B='Du bist schon eine Weile am Handy. Leg es weg und mach eine Pause.';;
    de.late) T="Bildschirmsperre in $1 s" B='Deine Schlafenszeit ist vorbei. Leg das Handy weg und schlaf.';;
    de.used_up) T='Heute Nacht nicht abschaltbar' B="Höchstens $1 Nächte in sieben Tagen, und die sind schon verbraucht.";;
    de.skipped) T='Heute Nacht kein Graumodus' B="Morgen um $1 wie gewohnt. In sieben Tagen noch möglich: $2.";;
    de.eased) T='Änderung der Schlafzeit gemerkt' B="Diese Nacht bleibt es bei $1 bis $2, danach gilt die Änderung.";;
    de.soon) T="In $1 min ist Schlafenszeit" B="Komm langsam zum Ende. Um $2 wird der Bildschirm grau, um $3 wieder farbig.";;
    de.bed) T='Schlafenszeit' B="Der Bildschirm bleibt bis $1 grau und lässt sich nicht zurückstellen. Wer weitermacht, wird immer wieder gesperrt.";;
    de.gray) T='Bildschirm ist grau' B="Zeit, das Handy wegzulegen. In etwa $1 min ist es vorbei, vorher geht es nicht.";;
    de.morning) T='Guten Morgen' B='Der Bildschirm ist wieder farbig.';;
    de.back) T='Bildschirm ist wieder farbig' B='Du hast bis zum Ende durchgehalten.';;

    pt.warn) T="A tela bloqueia em $1 s" B='Você já está no celular há um tempo. Largue-o e descanse um pouco.';;
    pt.late) T="A tela bloqueia em $1 s" B='Já passou da hora de dormir. Largue o celular e durma.';;
    pt.used_up) T='Não dá para desativar hoje' B="No máximo $1 noites a cada sete dias, e elas já foram usadas.";;
    pt.skipped) T='Sem tela cinza esta noite' B="Amanhã às $1, como sempre. Noites restantes em sete dias: $2.";;
    pt.eased) T='Mudança de horário anotada' B="Esta noite continua de $1 a $2. Depois disso, a mudança passa a valer.";;
    pt.soon) T="Hora de dormir em $1 min" B="Vá encerrando. Às $2 a tela fica cinza e volta ao normal às $3.";;
    pt.bed) T='Hora de dormir' B="A tela fica cinza até $1 e não dá para desativar. Se continuar no celular, ela vai bloquear várias vezes.";;
    pt.gray) T='Tela cinza' B="Hora de largar o celular. Volta sozinha em cerca de $1 min e não dá para desativar antes.";;
    pt.morning) T='Bom dia' B='A tela voltou a ter cores.';;
    pt.back) T='A tela voltou a ter cores' B='Você aguentou até o fim.';;

    ru.warn) T="Экран заблокируется через $1 с" B='Вы уже долго в телефоне. Отложите его и отдохните.';;
    ru.late) T="Экран заблокируется через $1 с" B='Время отбоя прошло. Отложите телефон и ложитесь спать.';;
    ru.used_up) T='Сегодня отключить нельзя' B="За семь дней можно отключить не больше $1 раз, и все уже использованы.";;
    ru.skipped) T='Сегодня без серого экрана' B="Завтра в $1 всё как обычно. Осталось отключений за семь дней: $2.";;
    ru.eased) T='Изменение времени сна записано' B="Этой ночью всё ещё с $1 до $2, потом вступит в силу.";;
    ru.soon) T="Через $1 мин пора спать" B="Заканчивайте дела. В $2 экран станет серым, в $3 вернётся цвет.";;
    ru.bed) T='Пора спать' B="Экран серый до $1, отключить нельзя. Если продолжать, он будет блокироваться снова и снова.";;
    ru.gray) T='Экран стал серым' B="Пора отложить телефон. Цвет вернётся примерно через $1 мин, раньше отключить нельзя.";;
    ru.morning) T='Доброе утро' B='Экран снова цветной.';;
    ru.back) T='Экран снова цветной' B='Вы продержались до конца.';;

    *.warn) T="Screen locks in $1 s" B='You have been on your phone for a while. Put it down and take a break.';;
    *.late) T="Screen locks in $1 s" B='It is past your bedtime. Put the phone down and get some sleep.';;
    *.used_up) T='Can’t turn it off tonight' B="You get $1 nights in seven days, and they are already used.";;
    *.skipped) T='No gray screen tonight' B="Back to normal tomorrow at $1. Nights left in seven days: $2.";;
    *.eased) T='Sleep schedule change saved' B="Tonight still runs from $1 to $2. The change applies after that.";;
    *.soon) T="Bedtime in $1 min" B="Time to wrap up. The screen turns gray at $2 and comes back at $3.";;
    *.bed) T='Time for bed' B="The screen is gray until $1 and can’t be turned off. Keep using the phone and it will lock again and again.";;
    *.gray) T='Screen is gray' B="Time to put the phone down. It comes back in about $1 min and can’t be turned off before then.";;
    *.morning) T='Good morning' B='The screen is back in color.';;
    *.back) T='The screen is back in color' B='You made it to the end.';;
    *) T=Kantodo B=$k;;
  esac
}
