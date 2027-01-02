# Índice del repo (dónde está cada cosa)

Usar este índice para ir directo al archivo. Para encontrar una función: `grep -n "fun nombre" archivo`.
Los archivos grandes se leen por partes (`offset`/`limit`), nunca enteros.

## Ziota / Solari — launchers de la tele (`PachiTV/`)
Dos sabores que se compilan juntos. Versiones en `PachiTV/app/build.gradle.kts` (cada sabor lleva la suya).
Paquete de los dos: `com/pachi/tv/`. Cómo se ve Ziota y por qué: `docs/DISENO.md`.

| Carpeta | Qué tiene |
|---|---|
| `app/src/pachi/` | **Ziota** (`com.pachi.tv`): pantallas nuevas (2.0), íconos `i_*.xml`, letras |
| `app/src/trabajo/` | **Solari** (`com.pachi.tv.trabajo`): pantallas de siempre, logos, `Vitrina.kt`. No tocar al cambiar Ziota |
| `app/src/main/` | Lo que comparten: manifiesto, `Pcs.kt`, `Botones.kt`, `ReceptorActualizacion.kt`, fondos y logos de apps |

### Compartido (`app/src/main/java/com/pachi/tv/`)
| Archivo | Qué hace |
|---|---|
| `Pcs.kt` | Prender PCs (Wake on LAN). **No tocar la lógica** |
| `Botones.kt` | Botones del control que abren apps |
| `ReceptorActualizacion.kt` | Rearma el botón Inicio después de actualizar |

### Ziota (`app/src/pachi/java/com/pachi/tv/`)
| Archivo | Qué hace |
|---|---|
| `MainActivity.kt` | Junta las piezas, teclas del control, abrir apps, qué capa está arriba |
| `Inicio.kt` | El Inicio: hora, favoritas, recientes, recomendación y categorías |
| `Renglon.kt`, `Ficha.kt`, `Caras.kt` | Una fila de fichas, una ficha, y el logo y color de cada app |
| `Linea.kt` | La línea de luz que marca lo elegido (una sola en toda la app) |
| `Movimiento.kt` | Resortes: todo lo que se mueve |
| `Escena.kt`, `Fondo.kt` | El fondo (nítido, y los pasos con que se desenfoca) y los tres fondos con su luz |
| `Estilo.kt` | Medidas, letras y colores |
| `Reloj.kt`, `Logo.kt` | La hora grande; el logo TF de un trazo y la mancha de luz (`Mancha`) que le da el resplandor en el protector y la presentación |
| `Capa.kt`, `Columna.kt` | Base de los paneles y las listas de opciones |
| `Menu.kt`, `Opciones.kt`, `Avisos.kt` | Menú de la izquierda, menú de una app (mantener OK), avisos cortos |
| `Centro.kt` | Centro de Control: Wi-Fi, volumen, Mi casa, PC, notificaciones, dormir |
| `MiCasa.kt` | Los aparatos de la casa: lista guardada, estado, órdenes, botones infrarrojos |
| `CasaPantalla.kt` | La pantalla «Mi casa»: aire, aparatos y botones en fichas, cambiarlas de lugar, y la que aprende las temperaturas |
| `MiCasaMenus.kt` | Los menús de «Mi casa» y la pantalla del QR de Smart Life |
| `Aire.kt` | El aire: reconocer el modelo (`assets/aires.bin` y tablas de SmartIR), temperaturas, prender y apagar |
| `SamsungTv.kt` | Volumen de la tele Samsung por Wi-Fi, con permiso propio (parecida a la del instalador). Las teclas del control entran por `InicioService.kt` |
| `TuyaNube.kt` | Cuenta de Smart Life (QR, aparatos y claves, órdenes por internet) |
| `TuyaLocal.kt` | Foco y enchufes por el Wi-Fi de casa (Tuya 3.1 a 3.5) |
| `Compartir.kt` | Las teles se pasan solas los botones del BroadLink |
| `BroadLink.kt` | Emisor infrarrojo: buscar, aprender y repetir botones |
| `Abiertas.kt` | Apps abiertas |
| `Ajustes.kt` | Ajustes |
| `Musica.kt`, `Isla.kt`, `MusicaPantalla.kt` | Qué suena, la isla y la música a pantalla completa |
| `Ritmo.kt` | Cuánto suena cada tono, para que la pantalla de música se mueva al ritmo |
| `Karaoke.kt` | La letra de la canción con sus tiempos (LRCLIB): elige entre varias y guarda lo ajustado a mano |
| `Clima.kt`, `Recomendacion.kt`, `Catalogo.kt` | Pronóstico (ipwho.is + Open-Meteo), serie del día (TVmaze) y la lista de donde sale |
| `Protector.kt`, `Dormir.kt`, `Arranque.kt`, `Despegue.kt` | Protector, temporizador, presentación al prender y salto al abrir una app |
| `Apps.kt`, `Sistema.kt`, `Guardado.kt` | Lista de apps y su orden, datos de la tele, lo que se guarda |
| `InicioService.kt` | Botón Inicio del control: trae a Ziota antes de que se vea la pantalla de Google o Amazon. También los botones remapeados |
| `Actualizar.kt` | Ziota se actualiza desde GitHub: mira si hay versión nueva, la baja y la instala. **Está igual en el instalador del celular: si se toca uno, tocar el otro** |
| `Alunara.kt` | Complemento de YouTube Music: baja Alunara de la página de su autor, comprueba su firma y la instala. Va como app aparte (motivo, en el archivo) |
| `Apagar.kt` | Apagar una PC: le manda la orden por ntfy.sh al programita de WoL Puente (código de apagado) |
| `Voz.kt` | «Ok Google, prendé la computadora»: escucha a Sinric Pro y llama a `Pcs.kt` |
| `Puente.kt`, `Mando.kt` | Para el celular: nombres y dibujos de las apps, las teclas por el camino rápido, y destrabar el enlace directo de Wi-Fi con el celular |

### Solari (`app/src/trabajo/java/com/pachi/tv/`)
`MainActivity.kt` (~2600 líneas, secciones con `grep -n "// ----------"`), `Tema.kt`, `AjustesPantalla.kt`, `CentroDeControl.kt`,
`AppsAbiertas.kt`, `IslaMusica.kt`, `MusicaEnPantalla.kt`, `Recomendacion.kt`, `Clima.kt`, `FondoConsola.kt`, `Protector.kt`, `InicioService.kt` y
`Vitrina.kt` (propiedades de solaribienesraices.com con QR).

Otros: textos `app/src/main/res/values/strings.xml`, fondos y logos de apps `app/src/main/res/drawable-nodpi/`,
reglas del producto `PachiTV/PRODUCT.md`, ideas viejas `Notas/rediseno-ziota.md`.

## App del celular — Shikitari Instalador (`ShikitariInstalador/`)
Código: `ShikitariInstalador/app/src/main/java/com/shikitari/instalador/`. Versión en `app/build.gradle.kts`.
Lleva los APK de Ziota/Solari adentro en `app/src/main/assets/`. Cómo se ve y por qué: `docs/DISENO.md`.

| Archivo | Qué hace |
|---|---|
| `AccionesTv.kt` | Lo que la app hace en la tele (listas de limpieza). **No modificar.** |
| `ConexionTv.kt` | Conexión adb inalámbrica con la tele |
| `../../../io/github/muntashirakon/adb/Canales.kt` | Arreglo de la librería de adb: que ninguna espera sea eterna |
| `Actualizar.kt` | La app del celular se actualiza desde GitHub (igual al de Ziota; el cartel está en `ui/EstadoApp.kt`) |
| `MisTvs.kt` | Teles guardadas, y buscarlas en el Wi-Fi |
| `SamsungTv.kt` | Volumen de la tele Samsung por Wi-Fi |
| `AyudaClaude.kt` | Ayuda con Claude (consulta la tele por adb) |
| `RecorteActivity.kt` | Recortar foto de portada |
| `Bitacora.kt` | Registro de cambios hechos en las teles |
| `ControlActivity.kt` | Solo listas de apps (la pantalla está en `ui/PantallaControl.kt`) |
| `MainActivity.kt` | Arranque y teclas de volumen del celular |
| `ui/App.kt` | Pestañas, navegación, la imagen de la tele y su luz |
| `ui/EstadoApp.kt` | Lógica general (tele conectada, cartel, instalar, Claude) |
| `ui/EstadoControl.kt`, `ui/MandoRapido.kt` | Control: apps de la tele, volumen, y las teclas por el camino rápido |
| `ui/PantallaControl.kt`, `ui/Superficie.kt` | Pestaña Control y la superficie de flechas y OK |
| `ui/PantallaApps.kt`, `ui/CarasTele.kt` | Pestaña Apps y el dibujo de cada app |
| `ui/PantallaMemoria.kt`, `ui/Memoria.kt` | Pestaña Optimizar: memoria y apps abiertas |
| `ui/PantallaOptimizar.kt`, `ui/AdaptadorPlan.kt`, `ui/PlanUi.kt` | Qué apagar en la tele: pantalla, motor y plan |
| `ui/PantallaMas.kt` | Pestaña Más y la página de cada pantalla de inicio |
| `ui/PantallaArchivos.kt`, `ui/EstadoArchivos.kt` | Archivos de la tele |
| `MisPcs.kt`, `Apagar.kt`, `ui/EstadoPcs.kt`, `ui/PantallaPcs.kt` | Computadoras (lo que hacía WoL Puente): buscarlas, prenderlas, apagarlas y pasarlas a la tele |
| `ui/PantallaAgregar.kt`, `ui/PantallaBotones.kt`, `ui/PantallaClaude.kt`, `ui/PantallaHistorial.kt` | Agregar una tele, botones del control, Claude e historial |
| `ui/Respaldo.kt` | Copia de seguridad de apps (APK) |
| `ui/Tele.kt`, `ui/VideoTv.kt`, `ui/RecetaVideo.kt` | La imagen de la tele, el video en vivo, y que la primera imagen salga sin esperar a las siguientes |
| `ui/Luz.kt`, `ui/Linea.kt` | La luz que sale de la tele y la línea que corre |
| `ui/Tema.kt`, `ui/Piezas.kt`, `ui/Hojas.kt`, `ui/Textos.kt` | Colores y letras, botones y filas, hojas de abajo, mensajes en criollo |

## Shikitari TV — launcher viejo (`MiLauncherTV/`, v1.5)
Código: `MiLauncherTV/app/src/main/java/com/milauncher/tv/` (`MainActivity.kt`, `Protector.kt`, `Portada.kt`,
`InicioService.kt`, `BotonInicioService.kt`, `Tema.kt`). Casi no se toca.

## Teles y documentación
| Dónde | Qué |
|---|---|
| `PachiTV/aire/armar.py` | Arma `assets/aires.bin`, para reconocer el aire por un botón. Correrlo solo si se cambia la versión de SmartIR en `Aire.kt` |
| `PachiTV/series/armar.py` | Arma `assets/series.bin`, las 8.500 series que se pueden recomendar. Correrlo antes de cada versión para sumar las nuevas |
| `PachiTV/medir/cuadros.sh` | Mide en una tele de verdad cuántos cuadros llegan a tiempo y en qué se va cada uno (cómo usarlo, arriba en el archivo) |
| `PachiTV/medir/inicio.sh` | Mide en una tele de verdad qué pasa al apretar Inicio: cuánto tarda en salir Ziota y si llega a verse la pantalla de la tele |
| `ShikitariInstalador/medir/control.sh` | Mide el control del celular con una tele de verdad: cuánto tarda un toque en llegar y qué tan seguido se mueve la imagen |
| `ShikitariInstalador/app/src/debug/…/ProbarVideo.kt`, `ProbarWifi.kt` | Pruebas que se corren en el celular por adb y no van en la app: qué decodificador muestra la primera imagen, y el enlace directo con la tele |
| `Notas/contexto.md` | Equipos, direcciones adb, versiones, lo aprendido |
| `Registros/firestick-cambios.txt` | Cambios hechos en cada tele (anotar acá) |
| `Registros/firestick-limpieza.txt` | Limpieza del Fire Stick |
| `Fire Stick/`, `Xiaomi Stick/` | LEEME, lista original de apps y `.bat` para restaurar |
| `Samsung Q6F – pasos.md` | Pasos de la tele Samsung |
| `LEEME.md` | Historia del proyecto (Chromecast, Shikitari TV) |
| `COMPILAR.md` | Cómo compilar y cómo publicar una versión |
| `publicar/publicar.ps1` | Publica una versión en GitHub para que las apps se actualicen solas |
| `docs/DISENO.md` | Cómo se ven Ziota y la app del celular, y las licencias de letras e íconos |

## No abrir salvo que se pida
Imágenes (`Notas/aura-capturas/`, `Notas/sleek-app/`, `Notas/fondos/`, `drawable-nodpi/`, `*.png`, `*.webp`),
fuentes (`assets/fuentes/`, `assets/letras/`, `res/font/`), HTML de pruebas en `Notas/`, `gradle/`, `build/`, `.gradle/`, `.impeccable/`.
