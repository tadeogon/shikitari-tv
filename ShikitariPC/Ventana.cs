using System.Diagnostics;

namespace ShikitariPC;

/// <summary>Ventana principal de Shikitari PC.</summary>
class Ventana : Form
{
    // Colores (oscuro, como la app del celular)
    static readonly Color Fondo = Color.FromArgb(18, 20, 24);
    static readonly Color Panel = Color.FromArgb(30, 33, 40);
    static readonly Color Borde = Color.FromArgb(52, 56, 66);
    static readonly Color Texto = Color.FromArgb(236, 238, 242);
    static readonly Color TextoDim = Color.FromArgb(150, 156, 170);
    static readonly Color Acento = Color.FromArgb(124, 92, 255);
    static readonly Color Verde = Color.FromArgb(70, 200, 120);
    static readonly Color Rojo = Color.FromArgb(240, 90, 90);

    readonly List<Tele> teles = Teles.Cargar();
    readonly ListBox lista = new();
    readonly Label estado = new();
    readonly TextBox registro = new();
    readonly ComboBox calidad = new();
    readonly CheckBox sonido = new();
    readonly TextBox textoParaMandar = new();
    readonly List<Process> pantallas = new();

    public Ventana()
    {
        Text = "Shikitari PC";
        try
        {
            using var ico = typeof(Ventana).Assembly.GetManifestResourceStream("icono.ico");
            if (ico != null) Icon = new Icon(ico);
        }
        catch { }
        BackColor = Fondo;
        ForeColor = Texto;
        Font = new Font("Segoe UI", 10f);
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(1040, 720);
        MinimumSize = new Size(900, 640);

        var raiz = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 2, Padding = new Padding(14), BackColor = Fondo };
        raiz.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 320));
        raiz.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        raiz.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        raiz.RowStyles.Add(new RowStyle(SizeType.Absolute, 150));
        Controls.Add(raiz);

        raiz.Controls.Add(ArmarIzquierda(), 0, 0);
        raiz.Controls.Add(ArmarDerecha(), 1, 0);

        registro.Multiline = true;
        registro.ReadOnly = true;
        registro.ScrollBars = ScrollBars.Vertical;
        registro.Dock = DockStyle.Fill;
        registro.BackColor = Panel;
        registro.ForeColor = TextoDim;
        registro.BorderStyle = BorderStyle.None;
        registro.Font = new Font("Consolas", 9.5f);
        var marcoRegistro = new Panel { Dock = DockStyle.Fill, Padding = new Padding(10), BackColor = Panel, Margin = new Padding(0, 10, 0, 0) };
        marcoRegistro.Controls.Add(registro);
        raiz.Controls.Add(marcoRegistro, 0, 1);
        raiz.SetColumnSpan(marcoRegistro, 2);

        PermitirArrastrar(this);
        FormClosing += (_, _) => Cerrar();
        Shown += (_, _) =>
        {
            Anotar("Hola. Elegí una tele y tocá \"Conectar\".");
            Anotar("Para instalar una app, arrastrá el archivo .apk a esta ventana.");
        };
    }

    // ---------- Armado de la pantalla ----------

    Control ArmarIzquierda()
    {
        var col = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 6, BackColor = Panel, Padding = new Padding(14), Margin = new Padding(0, 0, 10, 0) };
        col.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        col.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        col.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        col.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        col.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        col.RowStyles.Add(new RowStyle(SizeType.AutoSize));

        col.Controls.Add(new Label { Text = "Shikitari PC", Font = new Font("Segoe UI Semibold", 18f), AutoSize = true, ForeColor = Texto, Margin = new Padding(0, 0, 0, 10) });
        col.Controls.Add(Titulo("Mis teles"));

        lista.Dock = DockStyle.Fill;
        lista.BackColor = Fondo;
        lista.ForeColor = Texto;
        lista.BorderStyle = BorderStyle.None;
        lista.Font = new Font("Segoe UI", 11f);
        lista.IntegralHeight = false;
        lista.DoubleClick += async (_, _) => await Conectar();
        RefrescarLista();
        col.Controls.Add(lista);

        var botones = Fila();
        botones.Controls.Add(Boton("+ Agregar", (_, _) => Agregar()));
        botones.Controls.Add(Boton("Quitar", (_, _) => Quitar()));
        botones.Controls.Add(Boton("Vincular con código", async (_, _) => await Vincular()));
        col.Controls.Add(botones);

        var conectar = Boton("Conectar", async (_, _) => await Conectar(), principal: true);
        conectar.Font = new Font("Segoe UI Semibold", 12f);
        conectar.Dock = DockStyle.Top;
        conectar.Margin = new Padding(0, 8, 0, 8);
        col.Controls.Add(conectar);

        estado.AutoSize = true;
        estado.MaximumSize = new Size(280, 0);
        estado.ForeColor = TextoDim;
        estado.Text = "Sin conectar";
        col.Controls.Add(estado);
        return col;
    }

    Control ArmarDerecha()
    {
        var col = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, WrapContents = false, AutoScroll = true, BackColor = Fondo, Margin = new Padding(0) };

        // Ver la tele
        var ver = Seccion(col, "Ver y manejar la tele en la PC");
        var btnVer = Boton("Abrir la pantalla de la tele", async (_, _) => await VerPantalla(), principal: true);
        btnVer.Font = new Font("Segoe UI Semibold", 12f);
        ver.Controls.Add(btnVer);
        calidad.DropDownStyle = ComboBoxStyle.DropDownList;
        calidad.Items.AddRange(new object[] { "Liviana (mejor para el Fire Stick)", "Alta calidad" });
        calidad.SelectedIndex = 0;
        calidad.Width = 260;
        calidad.BackColor = Panel;
        calidad.ForeColor = Texto;
        calidad.FlatStyle = FlatStyle.Flat;
        calidad.Margin = new Padding(10, 10, 6, 6);
        ver.Controls.Add(calidad);
        sonido.Text = "Pasar el sonido a la PC";
        sonido.AutoSize = true;
        sonido.ForeColor = Texto;
        sonido.Margin = new Padding(6, 12, 6, 6);
        ver.Controls.Add(sonido);
        ver.Controls.Add(Ayuda("En esa ventana: clic = tocar · clic derecho = Atrás · flechas y Enter del teclado = el control · Alt+H = Inicio."));

        // Instalar
        var instalar = Seccion(col, "Instalar apps");
        instalar.Controls.Add(Boton("Elegir archivo .apk…", async (_, _) => await ElegirApk(), principal: true));
        instalar.Controls.Add(Boton("Mandar un archivo a la tele…", async (_, _) => await ElegirArchivo()));
        instalar.Controls.Add(Ayuda("También podés arrastrar archivos a esta ventana. Los .apk se instalan; lo demás va a la carpeta Download de la tele."));

        // Control remoto
        var control = Seccion(col, "Control remoto");
        control.Controls.Add(ArmarCruz());
        var teclas = new FlowLayoutPanel { AutoSize = true, FlowDirection = FlowDirection.LeftToRight, WrapContents = true, MaximumSize = new Size(420, 0), BackColor = Fondo, Margin = new Padding(16, 0, 0, 0) };
        teclas.Controls.Add(Tecla("Atrás", "KEYCODE_BACK"));
        teclas.Controls.Add(Tecla("Inicio", "KEYCODE_HOME"));
        teclas.Controls.Add(Tecla("Menú", "KEYCODE_MENU"));
        teclas.Controls.Add(Tecla("Vol −", "KEYCODE_VOLUME_DOWN"));
        teclas.Controls.Add(Tecla("Silencio", "KEYCODE_VOLUME_MUTE"));
        teclas.Controls.Add(Tecla("Vol +", "KEYCODE_VOLUME_UP"));
        teclas.Controls.Add(Tecla("⏪", "KEYCODE_MEDIA_REWIND"));
        teclas.Controls.Add(Tecla("⏯ Pausa", "KEYCODE_MEDIA_PLAY_PAUSE"));
        teclas.Controls.Add(Tecla("⏩", "KEYCODE_MEDIA_FAST_FORWARD"));
        teclas.Controls.Add(Tecla("⏻ Apagar / prender", "KEYCODE_POWER"));
        control.Controls.Add(teclas);

        // Más
        var mas = Seccion(col, "Más");
        mas.Controls.Add(Boton("Sacar captura de pantalla", async (_, _) => await Captura()));
        mas.Controls.Add(Boton("Apps instaladas…", async (_, _) => await AppsInstaladas()));
        textoParaMandar.Width = 260;
        textoParaMandar.BackColor = Panel;
        textoParaMandar.ForeColor = Texto;
        textoParaMandar.BorderStyle = BorderStyle.FixedSingle;
        textoParaMandar.Margin = new Padding(16, 10, 4, 6);
        textoParaMandar.PlaceholderText = "Escribir en la tele (buscador, usuario…)";
        textoParaMandar.KeyDown += async (_, e) => { if (e.KeyCode == Keys.Enter) { e.SuppressKeyPress = true; await MandarTexto(); } };
        mas.Controls.Add(textoParaMandar);
        mas.Controls.Add(Boton("Mandar texto", async (_, _) => await MandarTexto()));

        col.Resize += (_, _) =>
        {
            foreach (Control c in col.Controls) c.Width = col.ClientSize.Width - 24;
        };
        return col;
    }

    Control ArmarCruz()
    {
        var cruz = new TableLayoutPanel { ColumnCount = 3, RowCount = 3, Size = new Size(186, 186), BackColor = Fondo, Margin = new Padding(0) };
        for (int i = 0; i < 3; i++)
        {
            cruz.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 62));
            cruz.RowStyles.Add(new RowStyle(SizeType.Absolute, 62));
        }
        Button C(string t, string k, bool ok = false)
        {
            var b = Tecla(t, k, ok);
            b.AutoSize = false;
            b.Dock = DockStyle.Fill;
            b.Margin = new Padding(3);
            b.Font = new Font("Segoe UI", 14f);
            return b;
        }
        cruz.Controls.Add(C("▲", "KEYCODE_DPAD_UP"), 1, 0);
        cruz.Controls.Add(C("◀", "KEYCODE_DPAD_LEFT"), 0, 1);
        cruz.Controls.Add(C("OK", "KEYCODE_DPAD_CENTER", ok: true), 1, 1);
        cruz.Controls.Add(C("▶", "KEYCODE_DPAD_RIGHT"), 2, 1);
        cruz.Controls.Add(C("▼", "KEYCODE_DPAD_DOWN"), 1, 2);
        return cruz;
    }

    FlowLayoutPanel Seccion(FlowLayoutPanel col, string titulo)
    {
        var caja = new FlowLayoutPanel { AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, FlowDirection = FlowDirection.TopDown, WrapContents = false, BackColor = Panel, Padding = new Padding(14, 10, 14, 12), Margin = new Padding(0, 0, 0, 10) };
        caja.Controls.Add(Titulo(titulo));
        var fila = Fila();
        caja.Controls.Add(fila);
        col.Controls.Add(caja);
        return fila;
    }

    static FlowLayoutPanel Fila() => new() { AutoSize = true, FlowDirection = FlowDirection.LeftToRight, WrapContents = true, BackColor = Color.Transparent, Margin = new Padding(0), MaximumSize = new Size(700, 0) };

    static Label Titulo(string t) => new() { Text = t, AutoSize = true, ForeColor = Texto, Font = new Font("Segoe UI Semibold", 11.5f), Margin = new Padding(0, 0, 0, 6) };

    static Label Ayuda(string t) => new() { Text = t, AutoSize = true, MaximumSize = new Size(640, 0), ForeColor = TextoDim, Margin = new Padding(2, 8, 2, 2) };

    static Button Boton(string texto, EventHandler alTocar, bool principal = false)
    {
        var b = new Button
        {
            Text = texto,
            AutoSize = true,
            FlatStyle = FlatStyle.Flat,
            BackColor = principal ? Acento : Color.FromArgb(44, 48, 58),
            ForeColor = Color.White,
            Padding = new Padding(10, 5, 10, 5),
            Margin = new Padding(0, 4, 8, 4),
            Cursor = Cursors.Hand,
            UseVisualStyleBackColor = false,
        };
        b.FlatAppearance.BorderColor = principal ? Acento : Borde;
        b.Click += alTocar;
        return b;
    }

    Button Tecla(string texto, string codigo, bool principal = false) =>
        Boton(texto, async (_, _) => await MandarTecla(codigo), principal);

    void PermitirArrastrar(Control c)
    {
        c.AllowDrop = true;
        c.DragEnter += (_, e) => { if (e.Data?.GetDataPresent(DataFormats.FileDrop) == true) e.Effect = DragDropEffects.Copy; };
        c.DragDrop += async (_, e) =>
        {
            if (e.Data?.GetData(DataFormats.FileDrop) is string[] archivos) await RecibirArchivos(archivos);
        };
        foreach (Control hijo in c.Controls) PermitirArrastrar(hijo);
    }

    // ---------- Teles ----------

    void RefrescarLista(int elegir = -1)
    {
        var antes = lista.SelectedIndex;
        lista.Items.Clear();
        foreach (var t in teles) lista.Items.Add(t);
        if (lista.Items.Count > 0)
            lista.SelectedIndex = Math.Clamp(elegir >= 0 ? elegir : Math.Max(antes, 0), 0, lista.Items.Count - 1);
    }

    Tele? Elegida()
    {
        if (lista.SelectedItem is Tele t) return t;
        Anotar("Primero elegí una tele de la lista (o agregá una).");
        return null;
    }

    void Agregar()
    {
        var r = Preguntar("Agregar tele", "Nombre (como quieras llamarla)", "Living", "Dirección IP de la tele (ej. 192.168.100.68)", "");
        if (r == null) return;
        if (!Teles.LeerDireccion(r[1], out var ip, out var puerto))
        {
            MessageBox.Show(this, "Esa dirección no parece válida. Tiene que ser como 192.168.100.68", "Shikitari PC");
            return;
        }
        teles.Add(new Tele { Nombre = string.IsNullOrWhiteSpace(r[0]) ? "Tele" : r[0].Trim(), Ip = ip, Puerto = puerto });
        Teles.Guardar(teles);
        RefrescarLista(teles.Count - 1);
        Anotar($"Agregada: {teles[^1]}");
    }

    void Quitar()
    {
        if (Elegida() is not Tele t) return;
        if (MessageBox.Show(this, $"¿Sacar \"{t.Nombre}\" de la lista? (no le pasa nada a la tele)", "Shikitari PC", MessageBoxButtons.YesNo) != DialogResult.Yes) return;
        teles.Remove(t);
        Teles.Guardar(teles);
        RefrescarLista();
    }

    async Task Vincular()
    {
        var r = Preguntar("Vincular con código",
            "IP y puerto que muestra la tele en \"Vincular con código\" (ej. 192.168.100.2:37123)", "",
            "Código de 6 números", "");
        if (r == null) return;
        Anotar("Vinculando…");
        var (_, texto) = await Adb.Correr($"pair {r[0].Trim()} {r[1].Trim()}", 30);
        Anotar(texto.Contains("Successfully", StringComparison.OrdinalIgnoreCase)
            ? "Listo, vinculada. Ahora agregala con la IP y el puerto que dice \"Depuración inalámbrica\" (no el del código)."
            : "No se pudo vincular: " + texto);
    }

    async Task Conectar() => await Lista(forzar: true);

    /// <summary>Se asegura de que la tele elegida esté conectada. Devuelve su dirección o null.</summary>
    async Task<string?> Lista(bool forzar = false)
    {
        if (Elegida() is not Tele t) return null;
        var dir = t.Direccion;
        if (!forzar)
        {
            var (_, st) = await Adb.Correr($"-s {dir} get-state", 5);
            if (st.Trim() == "device") return dir;
        }

        PonerEstado($"Conectando con {t.Nombre}…", TextoDim);
        Anotar($"Conectando con {t}…");
        var (_, texto) = await Adb.Correr($"connect {dir}", 15);
        if (texto.Contains("cannot", StringComparison.OrdinalIgnoreCase) || texto.Contains("failed", StringComparison.OrdinalIgnoreCase)
            || texto.Contains("unable", StringComparison.OrdinalIgnoreCase) || texto.Contains("no contestó"))
        {
            PonerEstado("No la encuentro", Rojo);
            Anotar("No la encuentro. Fijate que la tele esté prendida, en el mismo Wi-Fi que la PC y con la depuración ADB activada.");
            return null;
        }

        bool avisado = false;
        for (int i = 0; i < 60; i++)
        {
            var (_, st) = await Adb.Correr($"-s {dir} get-state", 5);
            if (st.Trim() == "device")
            {
                var (_, modelo) = await Adb.Shell(dir, "getprop ro.product.model", 5);
                PonerEstado($"Conectada: {t.Nombre}\n{modelo.Trim()}", Verde);
                Anotar($"Conectada con {t.Nombre} ({modelo.Trim()}).");
                return dir;
            }
            if (st.Contains("unauthorized") && !avisado)
            {
                avisado = true;
                PonerEstado("Mirá la tele: aceptá el cartel", Color.Gold);
                Anotar("Mirá la tele: aparece \"¿Permitir depuración?\". Tildá \"Permitir siempre desde esta computadora\" y tocá Aceptar. (Solo pasa la primera vez.)");
            }
            await Task.Delay(1000);
        }
        PonerEstado("No se pudo conectar", Rojo);
        Anotar("No se pudo conectar. Si apareció el cartel en la tele, aceptalo y volvé a tocar Conectar.");
        return null;
    }

    void PonerEstado(string texto, Color color)
    {
        estado.Text = texto;
        estado.ForeColor = color;
    }

    // ---------- Ver la pantalla ----------

    async Task VerPantalla()
    {
        if (await Lista() is not string dir) return;
        var t = (Tele)lista.SelectedItem!;
        Anotar($"Abriendo la pantalla de {t.Nombre}… (tarda unos segundos)");
        var ultimas = new Queue<string>();
        var p = Adb.CrearPantalla(dir, $"{t.Nombre} — Shikitari PC", calidad.SelectedIndex == 0, sonido.Checked);
        void Guardar(string? linea)
        {
            if (string.IsNullOrWhiteSpace(linea)) return;
            lock (ultimas) { ultimas.Enqueue(linea); while (ultimas.Count > 8) ultimas.Dequeue(); }
        }
        p.OutputDataReceived += (_, e) => Guardar(e.Data);
        p.ErrorDataReceived += (_, e) => Guardar(e.Data);
        var inicio = DateTime.Now;
        p.Exited += (_, _) =>
        {
            var codigo = p.ExitCode;
            string detalle;
            lock (ultimas) detalle = string.Join("\n", ultimas);
            try
            {
                BeginInvoke(() =>
                {
                    pantallas.Remove(p);
                    if (codigo != 0 && (DateTime.Now - inicio).TotalSeconds < 20)
                        Anotar("La pantalla se cerró con un error:\n" + detalle);
                    else
                        Anotar("Se cerró la pantalla de la tele.");
                });
            }
            catch { }
        };
        try
        {
            p.Start();
            p.BeginOutputReadLine();
            p.BeginErrorReadLine();
            pantallas.Add(p);
        }
        catch (Exception e)
        {
            Anotar("No pude abrir la pantalla: " + e.Message);
        }
    }

    // ---------- Instalar y mandar archivos ----------

    async Task ElegirApk()
    {
        using var d = new OpenFileDialog { Filter = "Apps de Android (*.apk)|*.apk", Multiselect = true, Title = "Elegí la app para instalar en la tele" };
        if (d.ShowDialog(this) == DialogResult.OK) await RecibirArchivos(d.FileNames);
    }

    async Task ElegirArchivo()
    {
        using var d = new OpenFileDialog { Filter = "Todos los archivos (*.*)|*.*", Multiselect = true, Title = "Elegí qué mandar a la tele" };
        if (d.ShowDialog(this) == DialogResult.OK) await RecibirArchivos(d.FileNames, soloMandar: true);
    }

    async Task RecibirArchivos(string[] archivos, bool soloMandar = false)
    {
        if (archivos.Length == 0) return;
        if (await Lista() is not string dir) return;
        foreach (var archivo in archivos)
        {
            if (Directory.Exists(archivo)) { Anotar($"Salteo la carpeta {Path.GetFileName(archivo)} (mandá archivos sueltos)."); continue; }
            var nombre = Path.GetFileName(archivo);
            var mb = new FileInfo(archivo).Length / 1048576.0;
            var ext = Path.GetExtension(archivo).ToLowerInvariant();
            if (!soloMandar && ext == ".apk")
            {
                Anotar($"Instalando {nombre} ({mb:0.#} MB)…");
                var (_, texto) = await Adb.Correr($"-s {dir} install -r {Adb.Comillas(archivo)}", 600);
                if (texto.Contains("Success"))
                    Anotar($"✔ Listo: {nombre} quedó instalada.");
                else if (texto.Contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
                    Anotar($"✘ {nombre}: ya hay otra versión de esa app con otra firma. Hay que desinstalar la vieja primero (Apps instaladas…).");
                else if (texto.Contains("INSTALL_FAILED_VERSION_DOWNGRADE"))
                    Anotar($"✘ {nombre}: la tele ya tiene una versión más nueva de esa app.");
                else if (texto.Contains("INSTALL_FAILED_INSUFFICIENT_STORAGE"))
                    Anotar($"✘ {nombre}: no hay lugar en la tele.");
                else
                    Anotar($"✘ No se pudo instalar {nombre}:\n{texto}");
            }
            else if (!soloMandar && (ext == ".apks" || ext == ".xapk" || ext == ".apkm"))
            {
                Anotar($"✘ {nombre}: ese tipo de archivo ({ext}) no se puede instalar directo. Buscá la versión .apk.");
            }
            else
            {
                Anotar($"Mandando {nombre} ({mb:0.#} MB) a la carpeta Download de la tele…");
                var (codigo, texto) = await Adb.Correr($"-s {dir} push {Adb.Comillas(archivo)} /sdcard/Download/", 1800);
                Anotar(codigo == 0 ? $"✔ {nombre} quedó en Download." : $"✘ No se pudo mandar {nombre}:\n{texto}");
            }
        }
    }

    // ---------- Control remoto ----------

    async Task MandarTecla(string codigo)
    {
        if (await Lista() is not string dir) return;
        var (c, texto) = await Adb.Shell(dir, $"input keyevent {codigo}", 10);
        if (c != 0) Anotar("La tecla no llegó: " + texto);
    }

    async Task MandarTexto()
    {
        var texto = textoParaMandar.Text;
        if (string.IsNullOrEmpty(texto)) return;
        if (await Lista() is not string dir) return;
        if (texto.Any(ch => ch > 127)) Anotar("Ojo: la tele no acepta tildes ni ñ por este medio; esas letras pueden no aparecer.");
        // En la tele, los espacios van como %s y todo entre comillas simples
        var paraTele = "'" + texto.Replace("'", "'\\''").Replace(" ", "%s") + "'";
        var (c, salida) = await Adb.Correr($"-s {dir} shell {Adb.Comillas("input text " + paraTele)}", 15);
        if (c == 0) { Anotar($"Escrito en la tele: {texto}"); textoParaMandar.Clear(); }
        else Anotar("No se pudo escribir: " + salida);
    }

    // ---------- Más ----------

    async Task Captura()
    {
        if (await Lista() is not string dir) return;
        var carpeta = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyPictures), "Shikitari");
        Directory.CreateDirectory(carpeta);
        var archivo = Path.Combine(carpeta, $"tele-{DateTime.Now:yyyy-MM-dd_HH-mm-ss}.png");
        Anotar("Sacando captura…");
        if (await Adb.Binario(dir, "screencap -p", archivo))
        {
            Anotar($"✔ Captura guardada en {archivo}");
            try { Process.Start("explorer.exe", $"/select,{Adb.Comillas(archivo)}"); } catch { }
        }
        else
        {
            try { File.Delete(archivo); } catch { }
            Anotar("✘ No se pudo sacar la captura (algunas apps, como Netflix, no lo permiten).");
        }
    }

    async Task AppsInstaladas()
    {
        if (await Lista() is not string dir) return;
        var t = (Tele)lista.SelectedItem!;
        using var f = new Form
        {
            Text = $"Apps instaladas — {t.Nombre}",
            BackColor = Fondo, ForeColor = Texto, Font = Font, Icon = Icon,
            StartPosition = FormStartPosition.CenterParent, ClientSize = new Size(520, 560), MinimizeBox = false,
        };
        var apps = new ListBox { Dock = DockStyle.Fill, BackColor = Panel, ForeColor = Texto, BorderStyle = BorderStyle.None, IntegralHeight = false, Sorted = true };
        var abajo = new FlowLayoutPanel { Dock = DockStyle.Bottom, AutoSize = true, Padding = new Padding(8), BackColor = Fondo };
        var aviso = new Label { Dock = DockStyle.Top, AutoSize = false, Height = 40, ForeColor = TextoDim, Padding = new Padding(8, 8, 8, 0), Text = "Apps que se instalaron aparte (las del sistema no aparecen)." };

        async Task Cargar()
        {
            apps.Items.Clear();
            var (_, salida) = await Adb.Shell(dir, "pm list packages -3", 20);
            foreach (var linea in salida.Split('\n'))
            {
                var l = linea.Trim();
                if (l.StartsWith("package:")) apps.Items.Add(l["package:".Length..]);
            }
            aviso.Text = $"{apps.Items.Count} apps instaladas aparte (las del sistema no aparecen).";
        }

        abajo.Controls.Add(Boton("Abrir en la tele", async (_, _) =>
        {
            if (apps.SelectedItem is not string pkg) return;
            var (_, s) = await Adb.Shell(dir, $"monkey -p {pkg} -c android.intent.category.LEANBACK_LAUNCHER 1", 15);
            if (s.Contains("No activities found")) (_, s) = await Adb.Shell(dir, $"monkey -p {pkg} -c android.intent.category.LAUNCHER 1", 15);
            Anotar(s.Contains("No activities found") ? $"✘ {pkg} no se puede abrir así." : $"Abriendo {pkg} en la tele.");
        }, principal: true));
        abajo.Controls.Add(Boton("Desinstalar…", async (_, _) =>
        {
            if (apps.SelectedItem is not string pkg) return;
            if (MessageBox.Show(f, $"¿Desinstalar {pkg} de la tele?\n\nSe borra la app y sus datos. No se puede deshacer.", "Shikitari PC",
                    MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;
            var (_, s) = await Adb.Correr($"-s {dir} uninstall {pkg}", 60);
            Anotar(s.Contains("Success") ? $"✔ {pkg} desinstalada." : $"✘ No se pudo desinstalar {pkg}: {s}");
            await Cargar();
        }));
        abajo.Controls.Add(Boton("Actualizar lista", async (_, _) => await Cargar()));

        f.Controls.Add(apps);
        f.Controls.Add(aviso);
        f.Controls.Add(abajo);
        f.Shown += async (_, _) => await Cargar();
        f.ShowDialog(this);
    }

    // ---------- Comunes ----------

    void Anotar(string texto)
    {
        if (InvokeRequired) { BeginInvoke(() => Anotar(texto)); return; }
        registro.AppendText($"[{DateTime.Now:HH:mm}] {texto.Replace("\r", "").Replace("\n", Environment.NewLine + "        ")}{Environment.NewLine}");
    }

    /// <summary>Ventanita con dos campos. Devuelve lo escrito o null si se canceló.</summary>
    string[]? Preguntar(string titulo, string etiqueta1, string valor1, string etiqueta2, string valor2)
    {
        using var f = new Form
        {
            Text = titulo, BackColor = Fondo, ForeColor = Texto, Font = Font, Icon = Icon,
            StartPosition = FormStartPosition.CenterParent, FormBorderStyle = FormBorderStyle.FixedDialog,
            MaximizeBox = false, MinimizeBox = false, AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, Padding = new Padding(16),
        };
        var col = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, WrapContents = false };
        TextBox Campo(string etiqueta, string valor)
        {
            col.Controls.Add(new Label { Text = etiqueta, AutoSize = true, MaximumSize = new Size(420, 0), Margin = new Padding(0, 8, 0, 4) });
            var tb = new TextBox { Text = valor, Width = 420, BackColor = Panel, ForeColor = Texto, BorderStyle = BorderStyle.FixedSingle };
            col.Controls.Add(tb);
            return tb;
        }
        var a = Campo(etiqueta1, valor1);
        var b = Campo(etiqueta2, valor2);
        var botones = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 14, 0, 0) };
        var ok = Boton("Aceptar", (_, _) => { }, principal: true);
        ok.DialogResult = DialogResult.OK;
        var cancelar = Boton("Cancelar", (_, _) => { });
        cancelar.DialogResult = DialogResult.Cancel;
        botones.Controls.Add(ok);
        botones.Controls.Add(cancelar);
        col.Controls.Add(botones);
        f.Controls.Add(col);
        f.AcceptButton = ok;
        f.CancelButton = cancelar;
        return f.ShowDialog(this) == DialogResult.OK ? new[] { a.Text, b.Text } : null;
    }

    void Cerrar()
    {
        foreach (var p in pantallas.ToList())
        {
            try { if (!p.HasExited) p.Kill(true); } catch { }
        }
        Adb.Apagar();
    }
}
