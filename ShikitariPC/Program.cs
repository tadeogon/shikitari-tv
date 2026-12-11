namespace ShikitariPC;

static class Program
{
    [STAThread]
    static void Main()
    {
        ApplicationConfiguration.Initialize();
        try
        {
            Adb.Preparar();
        }
        catch (Exception e)
        {
            MessageBox.Show("No pude preparar la app:\n\n" + e.Message, "Shikitari PC", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return;
        }
        Application.Run(new Ventana());
    }
}
