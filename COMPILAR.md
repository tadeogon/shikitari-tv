# Cómo compilar en otra PC

Los APK no se suben (pesan mucho), así que en una PC nueva hay que compilarlos:

1. Instalar Android Studio (trae el SDK y Java).
2. Compilar los launchers primero, porque el instalador los lleva adentro:
   - `MiLauncherTV`  →  `gradlew assembleRelease`
   - `PachiTV`       →  `gradlew assembleRelease` (genera Pachi TV y Solari)
3. Después el instalador del celular:
   - `ShikitariInstalador`  →  `gradlew assembleRelease`

Los APK quedan en `app/build/outputs/apk/...` de cada proyecto.

La lista de series de «Para hoy» viene hecha (`PachiTV/app/src/pachi/assets/series.bin`). Para sumar las nuevas, de vez en
cuando y antes de compilar: `python PachiTV/series/armar.py` (baja los datos de TVmaze, unos minutos).

# Cómo publicar una versión

Ziota y el instalador del celular miran las publicaciones (Releases) de GitHub y ofrecen la versión nueva solos.
Publicar le llega a todos los que tengan las apps, también al amigo de Tade: solo cuando él dice «actualizá todo».

1. Subir `versionCode` y `versionName` de la app que cambió (`app/build.gradle.kts`). Las apps comparan el `versionCode`.
2. En la PC que tiene la clave con que se firman, con todo subido a `main`:

   `powershell -ExecutionPolicy Bypass -File publicar\publicar.ps1 -Novedades "Qué cambió, en una línea"`

   Compila, comprueba que la firma sea la de siempre (con otra, los aparatos la rechazan y no publica nada), arma
   `version.json` y crea la publicación con `gh`. Con `-SoloPreparar` deja todo en `publicar/salida` sin subir nada.
3. El proyecto tiene que seguir público: si pasa a privado, las apps dejan de encontrar las versiones.

Solari no se actualiza sola: se instala desde el celular, como siempre.
