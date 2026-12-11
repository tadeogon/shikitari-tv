using System.Diagnostics;
using System.IO.Compression;
using System.Reflection;
using System.Text;

namespace ShikitariPC;

/// <summary>Maneja adb.exe y scrcpy.exe (vienen adentro del .exe y se sacan la primera vez).</summary>
static class Adb
{
    public static string Carpeta { get; private set; } = "";
    static string AdbExe => Path.Combine(Carpeta, "adb.exe");
    static string ScrcpyExe => Path.Combine(Carpeta, "scrcpy.exe");

    /// <summary>Saca scrcpy/adb a %LOCALAPPDATA%\ShikitariPC\scrcpy si hace falta.</summary>
    public static void Preparar()
    {
        var baseDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ShikitariPC", "scrcpy");
        using var recurso = Assembly.GetExecutingAssembly().GetManifestResourceStream("scrcpy.zip")
            ?? throw new InvalidOperationException("Falta scrcpy adentro de la app.");
        var marca = recurso.Length.ToString();
        var archivoMarca = Path.Combine(baseDir, "version.txt");

        if (!File.Exists(archivoMarca) || File.ReadAllText(archivoMarca) != marca || BuscarScrcpy(baseDir) == null)
        {
            if (Directory.Exists(baseDir))
            {
                MatarServidorViejo(baseDir);
                try { Directory.Delete(baseDir, true); } catch { /* si algo quedó trabado, se pisa igual */ }
            }
            Directory.CreateDirectory(baseDir);
            using (var zip = new ZipArchive(recurso, ZipArchiveMode.Read))
                zip.ExtractToDirectory(baseDir, overwriteFiles: true);
            File.WriteAllText(archivoMarca, marca);
        }
        Carpeta = BuscarScrcpy(baseDir) ?? throw new InvalidOperationException("No se encontró scrcpy.exe.");
    }

    static string? BuscarScrcpy(string dir)
    {
        if (!Directory.Exists(dir)) return null;
        var f = Directory.GetFiles(dir, "scrcpy.exe", SearchOption.AllDirectories).FirstOrDefault();
        return f == null ? null : Path.GetDirectoryName(f);
    }

    static void MatarServidorViejo(string dir)
    {
        var viejo = Directory.Exists(dir) ? Directory.GetFiles(dir, "adb.exe", SearchOption.AllDirectories).FirstOrDefault() : null;
        if (viejo == null) return;
        try { using var p = Process.Start(new ProcessStartInfo(viejo, "kill-server") { CreateNoWindow = true, UseShellExecute = false }); p?.WaitForExit(5000); } catch { }
    }

    public static string Comillas(string texto) => "\"" + texto.Replace("\"", "\\\"") + "\"";

    /// <summary>Corre adb con argumentos y devuelve lo que contestó (salida + errores).</summary>
    public static async Task<(int codigo, string texto)> Correr(string argumentos, int segundos = 60)
    {
        var psi = new ProcessStartInfo(AdbExe, argumentos)
        {
            CreateNoWindow = true,
            UseShellExecute = false,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            StandardOutputEncoding = Encoding.UTF8,
            StandardErrorEncoding = Encoding.UTF8,
            WorkingDirectory = Carpeta,
        };
        using var p = new Process { StartInfo = psi };
        p.Start();
        var salida = p.StandardOutput.ReadToEndAsync();
        var errores = p.StandardError.ReadToEndAsync();
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(segundos));
        try { await p.WaitForExitAsync(cts.Token); }
        catch (OperationCanceledException)
        {
            try { p.Kill(true); } catch { }
            return (-1, "La tele no contestó a tiempo.");
        }
        var texto = ((await salida) + "\n" + (await errores)).Trim();
        return (p.ExitCode, texto);
    }

    /// <summary>adb -s tele shell comando</summary>
    public static Task<(int codigo, string texto)> Shell(string tele, string comando, int segundos = 20) =>
        Correr($"-s {tele} shell {comando}", segundos);

    /// <summary>Guarda en un archivo lo que devuelve un comando binario (por ejemplo screencap).</summary>
    public static async Task<bool> Binario(string tele, string comando, string destino, int segundos = 20)
    {
        var psi = new ProcessStartInfo(AdbExe, $"-s {tele} exec-out {comando}")
        {
            CreateNoWindow = true,
            UseShellExecute = false,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            WorkingDirectory = Carpeta,
        };
        using var p = new Process { StartInfo = psi };
        p.Start();
        _ = p.StandardError.ReadToEndAsync();
        using (var archivo = File.Create(destino))
        {
            using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(segundos));
            try
            {
                await p.StandardOutput.BaseStream.CopyToAsync(archivo, cts.Token);
                await p.WaitForExitAsync(cts.Token);
            }
            catch (OperationCanceledException) { try { p.Kill(true); } catch { } return false; }
        }
        return p.ExitCode == 0 && new FileInfo(destino).Length > 0;
    }

    /// <summary>Prepara (sin arrancar) scrcpy para ver y manejar la tele.</summary>
    public static Process CrearPantalla(string tele, string titulo, bool liviana, bool sonido)
    {
        var args = new StringBuilder($"-s {tele} --window-title {Comillas(titulo)}");
        if (liviana) args.Append(" --max-size 1280 --max-fps 30 --video-bit-rate 4M");
        if (!sonido) args.Append(" --no-audio");
        var psi = new ProcessStartInfo(ScrcpyExe, args.ToString())
        {
            CreateNoWindow = true,
            UseShellExecute = false,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            WorkingDirectory = Carpeta,
        };
        psi.Environment["ADB"] = AdbExe;
        return new Process { StartInfo = psi, EnableRaisingEvents = true };
    }

    public static void Apagar()
    {
        try
        {
            using var p = Process.Start(new ProcessStartInfo(AdbExe, "kill-server") { CreateNoWindow = true, UseShellExecute = false });
            p?.WaitForExit(3000);
        }
        catch { }
    }
}
