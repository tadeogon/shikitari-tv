using System.Text.Json;

namespace ShikitariPC;

public class Tele
{
    public string Nombre { get; set; } = "";
    public string Ip { get; set; } = "";
    public int Puerto { get; set; } = 5555;

    /// <summary>Lo que usa adb para nombrarla: ip:puerto</summary>
    public string Direccion => $"{Ip}:{Puerto}";
    public override string ToString() => $"{Nombre}  ({Direccion})";
}

/// <summary>Teles guardadas en %APPDATA%\ShikitariPC\teles.json</summary>
static class Teles
{
    static readonly string Archivo = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "ShikitariPC", "teles.json");

    public static List<Tele> Cargar()
    {
        try
        {
            if (File.Exists(Archivo))
                return JsonSerializer.Deserialize<List<Tele>>(File.ReadAllText(Archivo)) ?? new();
        }
        catch { }
        // Primera vez: arranca con el Fire Stick de la casa
        return new() { new Tele { Nombre = "Fire Stick", Ip = "192.168.100.68", Puerto = 5555 } };
    }

    public static void Guardar(List<Tele> lista)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(Archivo)!);
        File.WriteAllText(Archivo, JsonSerializer.Serialize(lista, new JsonSerializerOptions { WriteIndented = true }));
    }

    /// <summary>Acepta "192.168.0.5" o "192.168.0.5:5555".</summary>
    public static bool LeerDireccion(string texto, out string ip, out int puerto)
    {
        texto = texto.Trim();
        ip = texto; puerto = 5555;
        var dos = texto.LastIndexOf(':');
        if (dos > 0)
        {
            ip = texto[..dos];
            if (!int.TryParse(texto[(dos + 1)..], out puerto)) return false;
        }
        return System.Net.IPAddress.TryParse(ip, out _) && puerto is > 0 and < 65536;
    }
}
