using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using System.Diagnostics;

internal static class Program
{
    static readonly Uri Home = new("https://deivox.risingsunresell.workers.dev/studio");
    static bool Trusted(string address) => Uri.TryCreate(address, UriKind.Absolute, out var u)
        && u.Scheme == Home.Scheme && u.Host == Home.Host && u.Port == Home.Port && u.UserInfo.Length == 0;

    [STAThread]
    static int Main(string[] args)
    {
        ApplicationConfiguration.Initialize();
        bool smoke = args.Contains("--smoke-test");
        int result = 1;
        using var window = new Form {
            Text = "Deivox Studio", Width = 1360, Height = 900, MinimumSize = new Size(760, 520),
            StartPosition = FormStartPosition.CenterScreen, BackColor = Color.FromArgb(9, 12, 21),
            Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath)
        };
        var web = new WebView2 { Dock = DockStyle.Fill, DefaultBackgroundColor = window.BackColor };
        window.Controls.Add(web);
        window.Shown += async (_, _) => {
            try {
                var profile = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                    "Deivox", smoke ? "Smoke" : "Studio");
                var env = await CoreWebView2Environment.CreateAsync(null, profile);
                await web.EnsureCoreWebView2Async(env);
                if (window.IsDisposed) return;
                var core = web.CoreWebView2;
                core.Settings.AreHostObjectsAllowed = false;
                core.Settings.IsWebMessageEnabled = false;
                core.NavigationStarting += (_, e) => e.Cancel = !Trusted(e.Uri);
                core.NewWindowRequested += (_, e) => {
                    e.Handled = true;
                    if (e.IsUserInitiated && Uri.TryCreate(e.Uri, UriKind.Absolute, out var u) && u.Scheme == "https")
                        Process.Start(new ProcessStartInfo(u.AbsoluteUri) { UseShellExecute = true });
                };
                core.PermissionRequested += (_, e) => {
                    if (!Trusted(e.Uri) || e.PermissionKind != CoreWebView2PermissionKind.Microphone)
                        e.State = CoreWebView2PermissionState.Deny;
                };
                if (smoke) {
                    bool ok = Trusted(Home.AbsoluteUri) && !Trusted("https://example.com/") &&
                        !Trusted("http://" + Home.Host) && !Trusted("https://" + Home.Host + ".example.com/");
                    result = ok ? 0 : 2;
                    window.Close();
                    return;
                }
                core.Navigate(Home.AbsoluteUri);
                result = 0;
            } catch (Exception error) {
                if (!smoke && !window.IsDisposed)
                    MessageBox.Show(window, "Check that Microsoft Edge WebView2 Runtime is installed.\n\n" + error.Message, "Deivox could not start");
                window.Close();
            }
        };
        Application.Run(window);
        return result;
    }
}
