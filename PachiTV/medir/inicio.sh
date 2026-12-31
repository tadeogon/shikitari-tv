# Mide en una tele de verdad qué pasa al apretar Inicio: cuánto tarda en salir Ziota y si llega a verse la pantalla de la tele.
# Uso: adb push inicio.sh /data/local/tmp/  y después  adb shell sh /data/local/tmp/inicio.sh [app desde donde se aprieta]
# Dura unos 40 segundos y maneja la tele sola: correrlo solo si nadie la está usando. No cambia nada.
# Aprieta con un control de mentira (comando `hid`): `input keyevent` no sirve, porque no pasa por donde pasa el de verdad.
P=com.pachi.tv; D=/data/local/tmp
HOME_TELE=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)
L=${HOME_TELE%%/*}
APP=$1
if [ -z "$APP" ]; then for a in com.estrongs.android.pop org.videolan.vlc com.android.tv.settings; do pm path $a > /dev/null 2>&1 && APP=$a && break; done; fi
abrir(){ # Con el nombre completo de su pantalla: en Fire OS no alcanza con el de la app.
 for c in LEANBACK_LAUNCHER LAUNCHER; do q=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.$c $APP 2>/dev/null | tail -1); case "$q" in */*) am start -n "$q" > /dev/null 2>&1; return;; esac; done
 am start -a android.settings.SETTINGS > /dev/null 2>&1; }
adelante(){ dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity' | sed 's/.* u[0-9]* //;s/ .*//'; }
echo "pantalla de la tele: $HOME_TELE | se aprieta desde: $APP"
settings get secure enabled_accessibility_services | grep -q $P/ && echo "servicio de Ziota: prendido" || echo "servicio de Ziota: APAGADO"
dumpsys package $P | grep -E "versionName|READ_LOGS: granted" | tr -s ' ' | tr '\n' ' '; echo
rm -f $D/apretado.*
{
 echo '{"id":1,"command":"register","name":"Control de prueba","vid":6353,"pid":11331,"bus":"bluetooth","descriptor":[5,12,9,1,161,1,21,0,37,1,117,1,149,8,10,35,2,10,36,2,9,66,9,67,9,68,9,69,9,65,9,64,129,2,192]}'
 sleep 3
 for n in 1 2 3; do
  abrir; sleep 4
  adelante > $D/desde.$n; dumpsys gfxinfo $L reset > /dev/null 2>&1
  date +%s.%N > $D/apretado.$n
  echo '{"id":1,"command":"report","report":[1]}{"id":1,"command":"delay","duration":80}{"id":1,"command":"report","report":[0]}'
  sleep 4
  dumpsys gfxinfo $L 2>/dev/null | grep -m1 "Total frames" > $D/cuadros.$n
 done
} | hid - > /dev/null 2>&1
for n in 1 2 3; do
 T=$(cat $D/apretado.$n)
 echo "vuelta $n (ms desde que se soltó el botón, que estuvo 80 ms apretado) | desde $(cat $D/desde.$n) | la pantalla de la tele pintó $(sed 's/.*: //' $D/cuadros.$n) cuadros"
 logcat -b system,events,main -d -v epoch -T "${T%??????}" 2>/dev/null | awk -v T="$T" -v L="$L" -v P="$P" '
 {t=($1-T)*1000-80; if(t<-300||t>3900)next}
 /START u0/&&/category.HOME/&&index($0,"cmp=" L "/"){printf "  %5d  el sistema pide la pantalla de la tele\n",t}
 /START u0/&&index($0,"cmp=" P "/"){printf "  %5d  sale Ziota\n",t}
 /wm_on_resume_called/&&(index($0,L)||index($0,"tv.launcher")||index($0,"launcherx")){printf "  %5d  la pantalla de la tele queda adelante\n",t}
 /wm_on_resume_called/&&index($0,P){printf "  %5d  Ziota queda adelante\n",t}
 /FATAL|ANR in/{printf "  %5d  %s\n",t,substr($0,1,120)}'
done
rm -f $D/apretado.* $D/cuadros.* $D/desde.*
