# Contexto rápido (leer cuando haga falta, no entero cada vez)

Actualizado: 2026-12-31

## Equipos y versiones
| Equipo | Dirección adb | Versión |
|---|---|---|
| Fire Stick | 192.168.100.71:5555 (la dirección cambia: antes .68) | Ziota 2.0.21, Shikitari TV 1.5 |
| Chromecast (Android 14) | adb-23161HFDD5CD6T-GRh2rO._adb-tls-connect._tcp (192.168.100.2) | Ziota 2.0.21, Shikitari TV 1.5 (vinculado de nuevo el 31/12/2026; el puerto cambia, buscarlo con `adb mdns services`) |
| Celular Samsung | adb-R5CY5520NLJ-WguLmn._adb-tls-connect._tcp (192.168.100.77, cambia) | App instalador 5.1.1 |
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
- **El celular y el Fire Stick no se ven entre ellos, pero cada uno anda bien con el resto de la casa:** es el enlace directo de Wi-Fi (TDLS). Lo arma el celular mientras le llega la imagen de la tele. Unos 10 segundos después de cerrar la app (cuando no se mandan nada) lo suelta, y el Fire Stick no se entera: le sigue hablando por ahí. Sin arreglo duró 11 minutos (31/12, 14:15).
  - Se arregla soltándolo también desde la tele, **después** que el celular: lo hace `Mando.kt` (Ziota 2.0.9) si a los 8 segundos sin noticias el celular no contesta ningún ping. Y la app insiste mientras no conecta (Instalador 5.0.8).
  - No tratar de soltarlo al cerrar la app: se probó de tres maneras y las tres empeoran, porque el aviso viaja por ese mismo enlace y no llega.
  - Al medirlo, no mandar pings seguidos: también son hablarse, y le estiran la vida al enlace. Mirar `logcat | grep TDLS` en los dos, en vivo (el registro del Fire pierde líneas).
- **Desde la pantalla no se cierra un canal de la tele:** Android no deja usar la red desde ahí, la librería ya lo da por cerrado y nadie avisa. La tele seguía grabando su pantalla para nadie (hasta tres a la vez). Se cierra siempre desde otro hilo (`VideoTv.parar`, `MandoRapido.apagar`). El video escribe por qué se cierra: `logcat -s Video`.
- Lo que se abre en la tele con `shell:` se muere cuando se corta la conexión: para que siga hay que empezar con `trap '' HUP`.

- Ziota 2.0 y el instalador 5.0 cambiaron todo el diseño (`docs/DISENO.md`). El celular le pide a Ziota los dibujos de las apps (`Puente.kt`) y le manda las teclas por un camino rápido (`Mando.kt`); si la tele tiene una Ziota vieja, usa lo de antes.
- Después de instalar un launcher conviene `cmd package compile -m speed -f <paquete>`: anda fluido desde la primera vez (el instalador ya lo hace).

## Falta probar
- Volumen de la tele Samsung por Wi-Fi.
- Guardar Apple TV (.apks) y reinstalar una copia guardada.

## Prender la PC con la voz (Ziota 2.0.10, Instalador 5.1.0)
- Camino: Google Home → Sinric Pro (cuenta gratis de Tade) → `Voz.kt` en Ziota → `Pcs.prender`. Las claves se cargan en el celular (Más, Computadoras, Google Home) y viajan a la tele con «Pasar a la tele».
- Necesita el botón Inicio de Ziota activado: ese servicio la mantiene viva. Se ve cómo está con `content call --uri content://com.pachi.tv.puente --method voz`.
- Falta medir en una tele de verdad: que el aviso llegue con la tele en reposo.
- Apagar (Ziota 2.0.11, Instalador 5.1.1): `Apagar.kt` manda la orden por ntfy.sh al programita de WoL Puente que está en cada PC (carpeta `pc` de ese proyecto, `Instalar.cmd` como administrador). La clave es el código de apagado de cada PC: se carga en el celular y viaja a la tele. Windows avisa y se apaga a los 30 segundos.

## Actualizarse solas
- Actualizarse solas (Ziota 2.0.12, Instalador 5.1.2): `Actualizar.kt` mira el `version.json` de la última publicación de GitHub cada 6 horas. Android solo la acepta con la firma de siempre. Desde Android 12 no pregunta; en el Fire Stick (Android 11) sale el cartel del sistema. Cómo publicar: `COMPILAR.md`.
- Al cambiar el permiso de instalar apps (`REQUEST_INSTALL_PACKAGES`), Android cierra a Ziota y deja el servicio de Inicio figurando prendido pero sin arrancar («Crashed services» en `dumpsys accessibility`). Desde la 2.0.14 Ziota lo rearma a los 10 segundos, y el instalador 5.1.3 da ese permiso antes de instalar. Visto en la tele virtual con Android 11, donde la actualización completa anduvo: la encuentra, la baja, el sistema pregunta, instala y Ziota vuelve sola.
- Ese mismo cierre corta la instalación en curso: desde Ziota 2.0.15 e Instalador 5.1.4 la app no tapa el cartel del permiso y, al volver, ofrece la versión otra vez (`Actualizar.ofrecer`, `hayQueVolver`).

## Mi casa (Ziota 2.0.13)
- Centro de control > **Mi casa**: foco y enchufes de Smart Life, y botones del BroadLink RM mini 3.
- Desde la 2.0.26 es una pantalla: aire arriba, aparatos y botones en fichas. Mantener OK abre las opciones; «Cambiar de lugar» las mueve (cada tele guarda su orden).
- **Aire:** un control de aire manda todo junto (modo, grados, ventilador), por eso repetir «subir» no sube. `Aire.kt` reconoce el modelo por los botones
  ya enseñados (SmartIR, 388 modelos) o aprende de 18 a 28 grados uno por uno. Los códigos y la última temperatura viajan entre las teles como botones `aire#…`.
  El aire no contesta: lo que muestra Ziota es lo último que mandó. Solo frío por ahora.
- **Volumen de la Samsung:** las teclas de volumen del control del Fire Stick le llegan por Bluetooth (2/1/2027, `dumpsys audio`: «Amazon Fire TV Remote»), así que
  `InicioService` las atrapa y las manda por Wi-Fi, solo si la tele ya dio permiso y contesta. Si no, siguen por infrarrojo. Se apaga en Mi casa > Configurar.
- Desde la consola también: `aire` y `volumen` en `Puente.kt`.
- Smart Life se vincula una vez por tele con un QR (código de usuario + escanear). Usa el permiso público de Home Assistant; si Tuya lo
  cortara, lo ya vinculado sigue andando por el Wi-Fi mientras no se vuelva a vincular el aparato.
- Las órdenes van por el Wi-Fi de casa; si el aparato no contesta, por internet. Las claves quedan solo en la tele.
- Si se borra un aparato de Smart Life y se agrega de nuevo, cambia su clave: Configurar > Actualizar los aparatos.
- El termotanque (y lo que caliente, por el nombre) pide confirmación.
- Desde la consola: `vincular`, `casa` y `casaPoner` en `Puente.kt`.
- BroadLink: los botones aprendidos se comparten solos entre las teles de la casa desde la 2.0.16 (`Compartir.kt`, avisos UDP 38917 cifrados; las dos
  necesitan la misma clave de voz o el mismo Smart Life). Las teles se ponen al día al abrir Control infrarrojo o al arrancar Ziota. En su app tiene que estar apagado «Bloquear dispositivo».
