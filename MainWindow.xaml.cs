using System.Runtime.InteropServices;
using System.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.Graphics;
using WinRT.Interop;

namespace TvController;

public sealed partial class MainWindow : Window
{
    private static readonly string DataDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "TvController");
    private static readonly string OpenTargetPath = Path.Combine(DataDir, "open-target.txt");

    private readonly TvPower _power;
    private OpenTarget _openTarget;
    private readonly StringBuilder _log = new();

    public MainWindow()
    {
        InitializeComponent();
        _power = new TvPower(AppendLog);
        Title = "电视遥控";
        SystemBackdrop = new MicaBackdrop();
        ApplyWindowIcon();
        ApplyOpenTarget(LoadOpenTarget());
        ResizeToDip(440, 750);
    }

    private void ApplyWindowIcon()
    {
        try
        {
            Directory.CreateDirectory(DataDir);
            var path = Path.Combine(DataDir, "app.ico");
            using var src = typeof(App).Assembly.GetManifestResourceStream("TvController.Assets.app.ico");
            if (src is null)
            {
                return;
            }

            using (var dst = File.Create(path))
            {
                src.CopyTo(dst);
            }

            AppWindow.SetIcon(path);
        }
        catch
        {
            // 图标只是装饰，写文件失败不应阻止启动
        }
    }

    [DllImport("user32.dll")]
    private static extern uint GetDpiForWindow(IntPtr hwnd);

    private void ResizeToDip(int width, int height)
    {
        var hwnd = WindowNative.GetWindowHandle(this);
        var scale = GetDpiForWindow(hwnd) / 96.0;
        if (scale <= 0)
        {
            scale = 1.0;
        }

        AppWindow.Resize(new SizeInt32((int)(width * scale), (int)(height * scale)));
    }

    private async void OpenButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.OpenAsync(_openTarget));
    }

    // 选中即执行，并记住为主按钮的默认动作
    private async void OpenMenuItem_Click(object sender, RoutedEventArgs e)
    {
        var target = Enum.Parse<OpenTarget>((string)((FrameworkElement)sender).Tag);
        ApplyOpenTarget(target);
        SaveOpenTarget(target);
        await RunAsync(() => _power.OpenAsync(target));
    }

    private void ApplyOpenTarget(OpenTarget target)
    {
        _openTarget = target;
        var item = OpenMenu.Items.OfType<RadioMenuFlyoutItem>().First(i => (string)i.Tag == target.ToString());
        item.IsChecked = true;
        OpenButtonText.Text = item.Text;
        AutomationProperties.SetName(OpenButton, item.Text);
    }

    private static OpenTarget LoadOpenTarget()
    {
        try
        {
            return Enum.TryParse<OpenTarget>(File.ReadAllText(OpenTargetPath), out var target) && Enum.IsDefined(target)
                ? target
                : OpenTarget.Bilibili;
        }
        catch
        {
            return OpenTarget.Bilibili;
        }
    }

    private void SaveOpenTarget(OpenTarget target)
    {
        try
        {
            Directory.CreateDirectory(DataDir);
            File.WriteAllText(OpenTargetPath, target.ToString());
        }
        catch (Exception ex)
        {
            AppendLog("保存选项失败：" + ex.Message);
        }
    }

    private async void SleepButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.SleepAsync());
    }

    private async void BackButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.BackAsync());
    }

    private async void HomeButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.HomeAsync());
    }

    private async void VolumeUpButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.VolumeUpAsync());
    }

    private async void VolumeDownButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.VolumeDownAsync());
    }

    private async void MuteButton_Click(object sender, RoutedEventArgs e)
    {
        await RunAsync(() => _power.ToggleMuteAsync());
    }

    private async Task RunAsync(Func<Task<string>> action)
    {
        SetBusy(true, "执行中…");
        try
        {
            StatusText.Text = await action();
        }
        catch (Exception ex)
        {
            StatusText.Text = "失败：" + ex.Message;
            AppendLog("ERROR " + ex.Message);
        }
        finally
        {
            SetBusy(false, null);
        }
    }

    private void SetBusy(bool busy, string? status)
    {
        OpenButton.IsEnabled = !busy;
        OpenMoreButton.IsEnabled = !busy;
        SleepButton.IsEnabled = !busy;
        BackButton.IsEnabled = !busy;
        HomeButton.IsEnabled = !busy;
        VolumeUpButton.IsEnabled = !busy;
        VolumeDownButton.IsEnabled = !busy;
        MuteButton.IsEnabled = !busy;
        BusyRing.IsActive = busy;
        if (status is not null)
        {
            StatusText.Text = status;
        }
    }

    private void AppendLog(string line)
    {
        DispatcherQueue.TryEnqueue(() =>
        {
            _log.AppendLine(line);
            LogText.Text = _log.ToString();
        });
    }
}
