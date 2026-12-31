# Contexto rápido (leer cuando haga falta, no entero cada vez)

Actualizado: 2026-12-31

## Equipos y versiones
| Equipo | Dirección adb | Versión |
|---|---|---|
| Fire Stick | 192.168.100.71:5555 (la dirección cambia: antes .68) | Ziota 2.0.7, Shikitari TV 1.5 |
| Chromecast (Android 14) | adb-23161HFDD5CD6T-GRh2rO._adb-tls-connect._tcp (192.168.100.2) | Ziota 2.0.6, Shikitari TV 1.5 (vinculado de nuevo el 31/12/2026; el puerto cambia, buscarlo con `adb mdns services`) |
| Celular Samsung | adb-R5CY5520NLJ-WguLmn._adb-tls-connect._tcp (192.168.100.74, cambia) | App instalador 5.0.6 |
| Tele Samsung QN65Q6F | 192.168.100.67 (puertos 8001/8002) | volumen por Wi-Fi |

adb: `C:\Android\sdk\platform-tools\adb.exe` (en bash: `export MSYS_NO_PATHCONV=1`).

## Proyectos
- `PachiTV/` = Ziota (`com.pachi.tv`, carpeta `src/pachi`) y Solari (`com.pachi.tv.trabajo`, carpeta `src/trabajo`). Desde Ziota 2.0 cada uno tiene sus pantallas.
- `ShikitariInstalador/` = app del celular (`com.shikitari.instalador.nuevo`). Lleva Ziota/Solari adentro en `app/src/main/assets/`.
- Compilar: `./gradlew.bat assembleRelease --console=plain -q` en cada proyecto. Ver `COMPILAR.md`.
- Cada cambio en una TV se anota en `Registros/firestick-cambios.txt`.

## Reglas
- Probar en una sola TV; actualizar todo, APKs/ y GitHub solo cuando el usuario dice "actualizá todo".
- No tocar AccionesTv. Apps del sistema: solo `pm disable-user` / `pm uninstall -k --user 0`.
- No manejar la TV o el celular si el usuario los está usando (mirar qué hay en pantalla antes).

## Cosas aprendidas
- Fire Stick por HDMI ignora el volumen ("fixed volume device"): la app manda el volumen directo a la tele Samsung (la primera vez hay que elegir Permitir en la tele).
- Android 14 (Chromecast) y Fire OS no dejan que una app cierre otra: Apps abiertas lleva a "Forzar detención" en la información de la app.
- El celular Samsung corta la red de la app 5 s después de salir de ella; la app reconecta rápido al volver.
- Cuando el Fire Stick se despierta puede quedar en la pantalla de Amazon; Ziota aparece al mover el control.
- **El celular y el Fire Stick no se ven entre ellos, pero cada uno anda bien con el resto de la casa:** es el enlace directo de Wi-Fi (TDLS). Lo arma el celular mientras le llega la imagen de la tele, y al cerrar la app lo deja abierto más de un minuto: en ese rato se pierde entre el 20 y el 40 % de lo que se mandan. Una vez (31/12, 14:15) quedó trabado 11 minutos.
  - **No tratar de soltarlo al cerrar la app.** Se probó de tres maneras (31/12) y las tres empeoran: desde la tele sola o desde el celular solo quedan sin verse más de un minuto, y ponerse de acuerdo falla porque el aviso viaja por ese mismo enlace. Con el video andando se vuelve a armar en un segundo.
  - Lo que sí anda (Ziota 2.0.8, `Mando.kt`): si hace 80 segundos que no sabe nada del celular y no contesta ningún ping, lo suelta la tele. Vuelven en un segundo.
  - Si quedan sin verse más de dos minutos, desenchufar el Fire Stick 10 segundos. Para mirarlo: `logcat | grep TDLS` en los dos, en vivo (el registro del Fire pierde líneas), y `ProbarWifi` en `ShikitariInstalador/app/src/debug/`.
- Lo que se abre en la tele con `shell:` se muere cuando se corta la conexión: para que siga hay que empezar con `trap '' HUP`.

- Ziota 2.0 y el instalador 5.0 cambiaron todo el diseño (`docs/DISENO.md`). El celular le pide a Ziota los dibujos de las apps (`Puente.kt`) y le manda las teclas por un camino rápido (`Mando.kt`); si la tele tiene una Ziota vieja, usa lo de antes.
- Después de instalar un launcher conviene `cmd package compile -m speed -f <paquete>`: anda fluido desde la primera vez (el instalador ya lo hace).

## Falta probar
- Volumen de la tele Samsung por Wi-Fi.
- Guardar Apple TV (.apks) y reinstalar una copia guardada.
