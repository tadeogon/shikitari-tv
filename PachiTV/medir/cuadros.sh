# Mide en una tele de verdad cuántos cuadros de Ziota llegan a tiempo, parte por parte, y en qué se va cada uno.
# Uso: adb push cuadros.sh /data/local/tmp/  y después  adb shell sh /data/local/tmp/cuadros.sh
# Dura unos 30 segundos y maneja la tele sola: correrlo solo si nadie la está usando. No cambia nada.
# pantalla = armar el cuadro; dibujo = mandarlo a la placa de video; placa = pintarlo. Cada cuadro tiene 16,6 ms.
P=com.pachi.tv
limpiar(){ dumpsys gfxinfo $P reset > /dev/null; }
ver(){ dumpsys gfxinfo $P framestats | awk -F, -v S="$1" '
function p(a,n,q,  i,j,t){for(i=2;i<=n;i++){t=a[i];for(j=i-1;j>0&&a[j]>t;j--)a[j+1]=a[j];a[j+1]=t}return a[int((n-1)*q)+1]}
/^Flags,/{for(i=1;i<=NF;i++)c[$i]=i;next}
NF>14&&$1=="0"{v=$c["IntendedVsync"]+0;if(v<=ult)next
 if(ult){d=(v-ult)/16666667;if(d<1.5)uno++;else if(d<2.5)dos++;else if(d<6)tres++}
 ult=v;n++;ui[n]=($c["SyncQueued"]-$c["HandleInputStart"])/1e6;rt[n]=($c["SwapBuffers"]-$c["IssueDrawCommandsStart"])/1e6
 s=$c["SwapBuffers"]+0;g=$c["GpuCompleted"]+0;x=(s>ga)?s:ga;gp[n]=(g>x)?(g-x)/1e6:0;ga=g;dq[n]=$c["DequeueBufferDuration"]/1e6
 tot[n]=(($c["FrameCompleted"]>g?$c["FrameCompleted"]:g)-v)/1e6}
END{if(!n){print S": sin cuadros";exit}
 printf "%s: %d cuadros, seguidos %d, salta uno %d, salta mas %d | medio/p90 ms: pantalla %.1f/%.1f, dibujo %.1f/%.1f, placa %.1f/%.1f, espera %.1f/%.1f, total %.1f/%.1f\n",S,n,uno,dos,tres,p(ui,n,.5),p(ui,n,.9),p(rt,n,.5),p(rt,n,.9),p(gp,n,.5),p(gp,n,.9),p(dq,n,.5),p(dq,n,.9),p(tot,n,.5),p(tot,n,.9)}'; limpiar; }
k(){ for t in "$@"; do input keyevent $t; done; }
# Vuelve al Inicio, arriba de todo y sin nada abierto, y pone la cuenta en cero.
inicio(){ am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $P/.MainActivity > /dev/null 2>&1; sleep 2; limpiar; }
inicio
k DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT; sleep 1; ver "derecha"
k DPAD_LEFT DPAD_LEFT DPAD_LEFT; sleep 1; limpiar
k DPAD_DOWN; sleep 1; ver "baja a la segunda fila"
k DPAD_DOWN DPAD_DOWN; sleep 1; ver "baja dos mas"
k BACK; sleep 1.5; ver "vuelve arriba"
inicio
k BACK; sleep 1.2; ver "abre el menu"
k BACK; sleep 1.2; ver "cierra el menu"
# Con un tema sonando o en pausa, la primera flecha va a la barra de musica y la segunda abre el Centro de Control.
if dumpsys media_session | grep -q "state=PlaybackState {state=[236]"; then k DPAD_UP; sleep 1.2; ver "barra de musica"; fi
k DPAD_UP; sleep 1.2; ver "abre el Centro"
k BACK; sleep 1.2; ver "cierra el Centro"
inicio
sleep 2; ver "quieto"
