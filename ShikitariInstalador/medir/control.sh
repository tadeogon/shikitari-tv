#!/bin/bash
# Mide el control del celular con una tele de verdad: cuánto tarda un toque en llegar a la tele y qué tan seguido se mueve la imagen en vivo.
# Se corre en la PC (en Git Bash), con el celular en la pestaña Control, conectado a esa tele, y la tele en el Inicio de Ziota:
#   ADB=/c/Android/sdk/platform-tools/adb.exe bash control.sh CELU TELE XDER YDER XIZQ YIZQ
# CELU y TELE son los nombres que da `adb devices`; los números, dónde están la flecha derecha y la izquierda del control en el celular.
# Dura menos de un minuto. No cambia nada: solo mueve la línea de Ziota para un lado y para el otro.
ADB=${ADB:-adb}; CELU=$1; TELE=$2; XD=$3; YD=$4; XI=$5; YI=$6; P=com.shikitari.instalador.nuevo
export MSYS_NO_PATHCONV=1

# Cuánto adelanta el reloj de un equipo al de la PC, en ms: se le pregunta la hora 12 veces y vale la respuesta más rápida.
reloj(){
  coproc S { "$ADB" -s "$1" shell; }
  local mejor=999999 dif=0 a b h
  for i in $(seq 12); do
    a=${EPOCHREALTIME/[.,]/}; echo 'date +%s%6N' >&"${S[1]}"; read -r h <&"${S[0]}"; b=${EPOCHREALTIME/[.,]/}; h=${h//[^0-9]/}
    [ -n "$h" ] && [ $((b - a)) -lt $mejor ] && mejor=$((b - a)) && dif=$((h - (a + b) / 2))
  done
  echo exit >&"${S[1]}"; wait "$S_PID" 2>/dev/null
  echo "$((dif / 1000)) $((mejor / 2000))"
}
# Cuándo entraron los últimos toques o teclas de un equipo, en su propio reloj.
entradas(){ "$ADB" -s "$1" shell 'a=$(date +%s%3N); dumpsys input > /data/local/tmp/entradas.txt; b=$(date +%s%3N); echo "$a $b"; sed -n "/RecentQueue/,/PendingEvent\|InboundQueue/p" /data/local/tmp/entradas.txt | grep -oE "'"$2"'.*age=[0-9.]+" | sed "s/.*age=//"; rm -f /data/local/tmp/entradas.txt' | tr -d '\r'; }

read -r dc ec <<< "$(reloj "$CELU")"; read -r dt et <<< "$(reloj "$TELE")"
echo "relojes: celular $dc ms (±$ec), tele $dt ms (±$et)"
desde=${EPOCHREALTIME/[.,]/}; desde=$((desde / 1000 - 30))
"$ADB" -s "$CELU" shell "dumpsys gfxinfo $P reset > /dev/null; for i in 1 2 3 4; do input tap $XD $YD; sleep 0.7; done; sleep 0.5"
entradas "$CELU" MotionEvent > /tmp/c.txt; entradas "$TELE" KeyEvent > /tmp/t.txt
awk -v dc="$dc" -v dt="$dt" -v e="$((ec + et))" -v desde="$desde" '
 FNR==1{f++; m[f]=($1+$2)/2; r[f]=($2-$1)/2; next}
 {x=m[f]-$1-(f==1?dc:dt); if(x>=desde){n[f]++; h[f,n[f]]=x}}
 END{ if(n[1]!=8||n[2]!=8){print "no se puede comparar: de 4 toques (apretar y soltar) entraron " n[1]+0 " de 8 en el celular y " n[2]+0 " de 8 en la tele"; exit}
  for(k=0;k<4;k++){c=h[1,1+2*k]; t=h[2,1+2*k]; printf "toque %d: llega a la tele en %d ms\n",k+1,t-c}
  printf "(puede errar en ±%d ms)\n",e+r[1]+r[2]}' /tmp/c.txt /tmp/t.txt
# La imagen: cada cuadro del video hace que la app se dibuje de nuevo.
"$ADB" -s "$CELU" shell "sleep 1; dumpsys gfxinfo $P reset > /dev/null; for i in 1 2 3 4; do input tap $XI $YI; sleep 0.35; done; sleep 0.4; dumpsys gfxinfo $P framestats" | tr -d '\r' | awk -F, '
 /^Flags,/{for(i=1;i<=NF;i++)c[$i]=i;next}
 NF>14&&$1=="0"{v=$c["IntendedVsync"]+0;if(v<=ult)next;if(ult){d=(v-ult)/1e6;q++;if(d<12)a++;else if(d<20)b++;else if(d<40)g++;else if(d<200)h++}ult=v;t=($c["FrameCompleted"]-v)/1e6;n++;if(t>25)l++}
 END{printf "imagen en vivo: %d cuadros. Separados por 8 ms: %d, por 16: %d, por 25 a 33: %d, por más: %d. Tardaron más de 25 ms: %d\n",n,a,b,g,h,l}'
"$ADB" -s "$CELU" shell "dumpsys gfxinfo $P | grep -E 'Total frames|Janky frames:|50th|90th|99th' | head -5"
rm -f /tmp/c.txt /tmp/t.txt
