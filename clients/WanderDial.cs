using System;
using System.IO;
using System.Drawing;
using System.Net;
using System.Net.Http;
using System.Windows.Forms;
using System.Threading.Tasks;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

[assembly: System.Runtime.Versioning.TargetFramework(".NETFramework,Version=v4.8")]
[assembly: System.Reflection.AssemblyProduct("世界之声 · WanderDial")]
[assembly: System.Reflection.AssemblyVersion("0.1.10.0")]

sealed class WanderDial : Form
{
    // Keep the WebView origin and profile stable so upgrades retain saved stations.
    const string Root = "http://airdial.example/";
    const string Bridge = "http://bridge.airdial.example/relay?url=";
    const string Cors = "Access-Control-Allow-Origin: http://airdial.example\r\nAccess-Control-Expose-Headers: X-Final-Url\r\n";
    readonly WebView2 view = new WebView2();
    readonly HttpClient client = new HttpClient(new HttpClientHandler {
        UseCookies = false, AllowAutoRedirect = true, MaxAutomaticRedirections = 6,
        AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate
    }) { Timeout = TimeSpan.FromSeconds(55), MaxResponseContentBufferSize = 24 * 1024 * 1024 };
    readonly NotifyIcon tray = new NotifyIcon();
    readonly bool systemChinese = System.Globalization.CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "zh";
    readonly bool test;
    readonly string profile;

    [STAThread]
    static void Main(string[] args)
    {
        Application.EnableVisualStyles();
        ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
        Application.Run(new WanderDial(args.Length == 1 && args[0] == "--smoke-test"));
    }

    WanderDial(bool check)
    {
        test = check;
        profile = check ? Path.Combine(Path.GetTempPath(), "WanderDialTest-" + Guid.NewGuid())
            : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "AirDial");
        Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        Text = systemChinese ? "世界之声 · WanderDial" : "WanderDial";
        MinimumSize = new Size(760, 565);
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(1080, 738);
        AutoScaleMode = AutoScaleMode.Dpi;
        BackColor = Color.FromArgb(247, 246, 240);
        Controls.Add(view);
        view.Dock = DockStyle.Fill;
        if (test) { ShowInTaskbar = false; Opacity = 0; }
        tray.Icon = Icon;
        tray.Text = Text;
        tray.DoubleClick += delegate { Restore(); };
        var menu = new ContextMenuStrip();
        menu.Items.Add("打开世界之声", null, delegate { Restore(); });
        menu.Items.Add("停止播放", null, delegate { if (view.CoreWebView2 != null) view.ExecuteScriptAsync("window.radioCommand({type:'stop'})"); });
        menu.Items.Add("退出", null, delegate { Close(); });
        tray.ContextMenuStrip = menu;
        SetLanguage(systemChinese);
        Resize += delegate {
            if (!test && WindowState == FormWindowState.Minimized) { tray.Visible = true; Hide(); }
        };
        FormClosed += delegate { tray.Dispose(); client.Dispose(); };
        Load += Start;
    }

    void SetLanguage(bool chinese)
    {
        Text = tray.Text = chinese ? "世界之声 · WanderDial" : "WanderDial";
        var items = tray.ContextMenuStrip.Items;
        items[0].Text = chinese ? "打开世界之声" : "Open WanderDial";
        items[1].Text = chinese ? "停止播放" : "Stop playback";
        items[2].Text = chinese ? "退出" : "Quit";
    }

    void Restore()
    {
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
        tray.Visible = false;
    }

    async void Start(object sender, EventArgs args)
    {
        try {
            var env = await CoreWebView2Environment.CreateAsync(null, profile);
            await view.EnsureCoreWebView2Async(env);
            var core = view.CoreWebView2;
            core.SetVirtualHostNameToFolderMapping("airdial.example", Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "ui"),
                CoreWebView2HostResourceAccessKind.Deny);
            core.Settings.AreDefaultContextMenusEnabled = false;
            core.Settings.AreDevToolsEnabled = false;
            core.Settings.IsWebMessageEnabled = false;
            core.Settings.AreHostObjectsAllowed = false;
            core.NavigationStarting += (s,e) => { e.Cancel = e.Uri != Root + "index.html"; };
            core.NewWindowRequested += (s,e) => { e.Handled = true; };
            core.PermissionRequested += (s,e) => { e.State = CoreWebView2PermissionState.Deny; };
            core.DownloadStarting += (s,e) => { e.Cancel = true; };
            core.AddWebResourceRequestedFilter("http://bridge.airdial.example/*", CoreWebView2WebResourceContext.All);
            core.WebResourceRequested += Relay;
            await core.AddScriptToExecuteOnDocumentCreatedAsync(
                systemChinese ? "window.airDialSystem='zh'" : "window.airDialSystem='en'");
            core.DocumentTitleChanged += delegate {
                if (core.DocumentTitle == "WanderDial" || core.DocumentTitle == "世界之声 · WanderDial")
                    SetLanguage(core.DocumentTitle != "WanderDial");
            };
            if (test) core.IsMuted = true;
            core.Navigate(Root + "index.html");
            if (test) await Smoke(core);
        } catch (Exception e) {
            if (test) File.WriteAllText("smoke-error.txt", e.ToString());
            else MessageBox.Show((systemChinese ? "请检查程序文件是否完整，并安装 Microsoft Edge WebView2 运行时。" :
                "Check the application files and install Microsoft Edge WebView2 Runtime.") +
                "\nhttps://go.microsoft.com/fwlink/p/?LinkId=2124703\n\n" + e.Message, Text);
            Close();
        }
    }

    // WebView2 plays progressive audio directly. Only bounded playlists, segments and
    // catalog files use this cookie-free bridge. No socket is exposed on the machine.
    async void Relay(object sender, CoreWebView2WebResourceRequestedEventArgs e)
    {
        var core = (CoreWebView2)sender;
        var pending = e.GetDeferral();
        try {
            const string prefix = Bridge;
            Uri target;
            if (e.Request.Method != "GET" || !e.Request.Uri.StartsWith(prefix) ||
                !Uri.TryCreate(Uri.UnescapeDataString(e.Request.Uri.Substring(prefix.Length)), UriKind.Absolute, out target)
                || (target.Scheme != "http" && target.Scheme != "https") || target.IsLoopback || target.UserInfo.Length != 0)
                throw new InvalidDataException();
            using (var req = new HttpRequestMessage(HttpMethod.Get, target)) {
                req.Headers.UserAgent.ParseAdd("WanderDial/0.1.10");
                if (e.Request.Headers.Contains("Range")) req.Headers.Range =
                    System.Net.Http.Headers.RangeHeaderValue.Parse(e.Request.Headers.GetHeader("Range"));
                using (var response = await client.SendAsync(req)) {
                    var data = await response.Content.ReadAsByteArrayAsync();
                    string headers = "Cache-Control: no-store\r\nContent-Type: application/octet-stream\r\nX-Content-Type-Options: nosniff\r\nX-Final-Url: " + response.RequestMessage.RequestUri.AbsoluteUri;
                    if (test) File.AppendAllText("bridge.log", target.Host + " " + response.StatusCode + " " + data.Length + "\n");
                    e.Response = core.Environment.CreateWebResourceResponse(new MemoryStream(data), (int)response.StatusCode, "Radio", Cors + headers);
                }
            }
        } catch (Exception error) {
            if (test) File.AppendAllText("bridge.log", error.ToString() + "\n");
            if (!IsDisposed) e.Response = core.Environment.CreateWebResourceResponse(null, 502, "Unavailable", Cors);
        } finally { pending.Complete(); }
    }

    async Task Smoke(CoreWebView2 core)
    {
        for (int i = 0; i < 100; ++i) {
            await Task.Delay(200);
            if (await core.ExecuteScriptAsync("!!document.querySelector('.station')") == "true") break;
        }
        using (var file = File.Create("smoke.png")) await core.CapturePreviewAsync(CoreWebView2CapturePreviewImageFormat.Png, file);
        using (var log = new StreamWriter("smoke.txt")) {
            log.AutoFlush = true;
            log.WriteLine(await core.ExecuteScriptAsync("document.body.innerText.slice(0,450)"));
            await core.ExecuteScriptAsync("document.querySelector('#update').click()");
            foreach (var index in new int[] {0,4}) {
                await core.ExecuteScriptAsync("document.querySelectorAll('.station')[" + index + "].click()");
                for(int tick = 0; tick < 40; ++tick) {
                    await Task.Delay(500);
                    var status = await core.ExecuteScriptAsync("radioCommand({type:'state'}).status");
                    if (status == "\"live\"" || status == "\"failed\"") break;
                }
                log.WriteLine(await core.ExecuteScriptAsync("radioCommand({type:'state'})"));
            }
            for(int i = 0; i < 80; i++) {
                if (await core.ExecuteScriptAsync("document.querySelector('#update').disabled") == "false") break;
                await Task.Delay(250);
            }
            log.WriteLine(await core.ExecuteScriptAsync("document.querySelector('#checked').textContent"));
            foreach (string mode in new string[] {"en", "zh", "system"}) {
                await core.ExecuteScriptAsync("document.getElementById('language').value='" + mode + "';document.getElementById('language').dispatchEvent(new Event('change'))");
                await Task.Delay(350);
                log.WriteLine(mode + " " + Text + " " + tray.ContextMenuStrip.Items[2].Text + " " +
                    await core.ExecuteScriptAsync("[document.documentElement.lang,document.querySelector('#heading').textContent,radioCommand({type:'state'}).status]"));
                using (var file = File.Create("smoke-" + mode + ".png"))
                    await core.CapturePreviewAsync(CoreWebView2CapturePreviewImageFormat.Png, file);
            }
        }
        Close();
    }
}
