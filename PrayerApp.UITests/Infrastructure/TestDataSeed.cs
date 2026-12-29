using System.Diagnostics;
using System.Xml.Linq;
using PrayerApp.Models;
using PrayerApp.Services;

namespace PrayerApp.UITests.Infrastructure;

/// <summary>
/// Builds a deterministic SQLite seed DB on the host and pushes it to the Android
/// emulator's app data dir before each suite run. Guarantees tests start with a
/// known baseline: user Collections, Cards, Prayers, answered/favorite/tagged
/// examples — so data-dependent tests don't fail just because the emulator is
/// fresh or a destructive test wiped state on a prior run.
///
/// Uses the app's real DBService so the seed schema is always in sync with the
/// app. No-op on iOS for now (follow-on pass once Android is green).
/// </summary>
internal static class TestDataSeed
{
    /// <summary>Seed the platform's device/simulator before the suite runs. No-op off-platform.</summary>
    public static async Task SeedAsync()
    {
        if (TestConfig.IsAndroid)
            await SeedAndroidAsync();
        else if (TestConfig.IsIOS)
            await SeedIOSAsync();
    }

    /// <summary>
    /// Pre-seed iOS NSUserDefaults so the app starts past onboarding. Bypasses the
    /// welcome popup and the entire onboarding flow without depending on Appium to
    /// dismiss it from the UI. Mirrors how Settings.OnboardingComplete is persisted
    /// (Preferences.Set → NSUserDefaults on iOS) — value is read on the next app
    /// launch, which happens when Appium activates the bundle after SeedAsync()
    /// terminates it. No-op on Android (keeps the existing in-suite dismissal
    /// flow until the Android toolchain returns).
    /// </summary>
    public static async Task PreSeedOnboardingCompleteAsync()
    {
        if (!TestConfig.IsIOS) return;

        // Mirrors PrayerApp.Services.Settings: Preferences.Set(nameof(OnboardingComplete), true)
        // — `defaults write -bool YES` is the NSUserDefaults equivalent of bool=true.
        await RunSimctlAsync(
            $"spawn {TestConfig.IOSUdid} defaults write {TestConfig.IOSBundleId} OnboardingComplete -bool YES");
    }

    /// <summary>
    /// Android-only: uninstall the UiAutomator2 instrumentation server packages so the
    /// NEXT Appium session redeploys them clean (issue #191, which also closes #192). On a
    /// long Android run the shared UiAutomator2 instrumentation accumulates state and
    /// eventually wedges ("instrumentation process is not running"), crashing the in-flight
    /// test (#191 ArchiveTests.Archive_Capture_Screenshots) and the test that inherits the
    /// wedged session right after it (#192 Cards_ArchiveChip_MovesCardToArchivedSection).
    /// Folded into the existing session-recreate cadence (AppiumSetup.RecreateDriver) so it
    /// bounds instrumentation drift the same way #164 bounds session drift — riding the one
    /// SessionRecreateCadence counter, no second cadence. Uninstalling makes the fresh
    /// CreateDriver reinstall a clean server.
    /// <para>
    /// These are Appium's OWN helper packages (io.appium.uiautomator2.server[.test]), NOT
    /// the app under test, so this is distinct from the "never adb-uninstall the MAUI Debug
    /// APK" rule — that would wipe the FastDev override assemblies; this only makes Appium
    /// reinstall its instrumentation server on the next connect.
    /// </para>
    /// <para>
    /// Best-effort (mirrors AppiumSetup.ApplyAndroidTreeReadSettings): a not-installed
    /// server exits non-zero (allowFailure) and a missing adb throws — both are swallowed so
    /// recovery NEVER aborts session creation; the session just keeps the wedged
    /// instrumentation. No-op off Android.
    /// </para>
    /// </summary>
    public static async Task RecoverAndroidInstrumentationAsync()
    {
        if (!TestConfig.IsAndroid) return;

        try
        {
            await RunAdbAsync($"uninstall {TestConfig.UiAutomator2ServerPackage}", allowFailure: true);
            await RunAdbAsync($"uninstall {TestConfig.UiAutomator2ServerTestPackage}", allowFailure: true);
        }
        catch
        {
            // adb missing/unreachable shouldn't abort the recreate — see summary.
        }
    }

    public static async Task SeedAndroidAsync()
    {
        if (!TestConfig.IsAndroid) return;

        // Always seed to a fresh temp file — guarantees a clean baseline on each run.
        // If the SeedDataAsync idempotency check (cardCount > 0) ever fired against a
        // pre-populated file, our Family/Work/Friends seed would duplicate; starting
        // from empty avoids that entirely.
        string tempPath = Path.Combine(Path.GetTempPath(), $"prayer_seed_{Guid.NewGuid():N}.db");

        try
        {
            await BuildSeedDbAsync(tempPath);
            await PushSeedToDeviceAsync(tempPath);
            if (IsUpgradeGate) await SeedUpgradeGatePreferencesAsync();
        }
        finally
        {
            TryDelete(tempPath);
        }
    }

    public static async Task SeedIOSAsync()
    {
        if (!TestConfig.IsIOS) return;

        // Fresh temp file per run (see SeedAndroidAsync for rationale).
        string tempPath = Path.Combine(Path.GetTempPath(), $"prayer_seed_{Guid.NewGuid():N}.db");

        try
        {
            await BuildSeedDbAsync(tempPath);
            await PushSeedToSimulatorAsync(tempPath);
            if (IsUpgradeGate) await SeedUpgradeGatePreferencesAsync();
        }
        catch (Exception ex) when (!IsUpgradeGate)
        {
            // Don't block the run on a seed failure — let the suite start against
            // whatever state the sim has and surface data-dependent failures in
            // triage. Matches the Android intent (seed is best-effort baseline).
            // The upgrade gate rethrows: a half-seeded install would fail it for the wrong reason.
            Console.WriteLine($"[TestDataSeed] iOS seed failed: {ex.Message}");
        }
        finally
        {
            TryDelete(tempPath);
        }
    }

    private static async Task BuildSeedDbAsync(string path)
    {
        var db = new DBService(path);

        // Wire model static so model.SaveAsync() works during seed.
        // These statics are process-local — they don't affect the app on the device,
        // which runs in a separate process with its own statics.
        PrayerCard.SetDBService(db);
        PrayerTag.SetDBService(db);
        PrayerCardTag.SetDBService(db);
        Prayer.SetDBService(db);
        PrayerInteraction.SetDBService(db);
        CardBox.SetDBService(db);

        // UpdateSchema runs automatically in the constructor, but SeedDataAsync
        // awaits it internally. Calling SeedDataAsync creates the app's first-run
        // baseline ("General" card, three default tags, sample prayers).
        await db.SeedDataAsync();

        // Layer on UITest-specific baseline data.
        await SeedUITestContentAsync();
        if (IsUpgradeGate) await SeedUpgradeGateContentAsync();

        await db.CloseAsync();
    }

    private static async Task SeedUITestContentAsync()
    {
        // Three user-created collections (Family / Work / Friends) with cards + prayers,
        // plus a "UITest Collection" / "UITest Card" / "UI Test Prayer" set used by
        // existing tests that probe for those specific names.

        var now = DateTime.Now;

        var familyBox = new CardBox { Name = "Family", IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await familyBox.SaveAsync();

        var workBox = new CardBox { Name = "Work", IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await workBox.SaveAsync();

        var friendsBox = new CardBox { Name = "Friends", IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await friendsBox.SaveAsync();

        var uitestBox = new CardBox { Name = "UITest Collection", IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await uitestBox.SaveAsync();

        await SeedCardWithPrayersAsync(familyBox.Id, "Parents", new[]
        {
            ("Dad's health", "Recovery from surgery.", false),
            ("Mom's travel", "Safe trip home.", false),
        });
        await SeedCardWithPrayersAsync(familyBox.Id, "Kids", new[]
        {
            ("School year", "Strength for the new term.", false),
            ("Friendships", "Kind friends at school.", false),
            ("Sports season", "Safety and fun.", false),
        });

        await SeedCardWithPrayersAsync(workBox.Id, "Team", new[]
        {
            ("Big launch", "Smooth release.", false),
            ("Hiring", "Right candidates.", false),
        }, isFavorite: true);

        await SeedCardWithPrayersAsync(friendsBox.Id, "Small Group", new[]
        {
            ("Weekly meeting", "Meaningful discussion.", false),
            ("Chris's job search", "Open doors.", true), // Answered
        });
        await SeedCardWithPrayersAsync(friendsBox.Id, "College", new[]
        {
            ("Class of '22 reunion", "Good turnout.", false),
        });

        // UITest Card lives at top level (BoxId = 0, "Loose Cards") — NOT inside
        // UITest Collection. User-box accordion sections render collapsed by default
        // on the Prayer Cards page, which would hide a card inside them from the UI
        // tree and break any test that scrolls for "UITest Card" by visible text.
        // Loose Cards renders flat and is always visible.
        await SeedCardWithPrayersAsync(boxId: 0, "UITest Card", new[]
        {
            ("UI Test Prayer", "Canonical test prayer used by existing UI tests.", false),
        });

        // Dedicated throwaway targets for destructive tests. Each delete test
        // targets its own "UITest Delete Target" entry instead of the shared
        // UITest baseline — so UITest Collection / UITest Card remain stable for
        // downstream non-destructive tests regardless of run order.
        var deleteColA = new CardBox { Name = TestSeedFixtures.DeleteCollectionA, IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await deleteColA.SaveAsync();
        await SeedCardWithPrayersAsync(deleteColA.Id, TestSeedFixtures.DeleteCardA, new[]
        {
            ("Throwaway prayer A", "Deleted by Boxes_DeleteCollection_DeleteAllCards.", false),
        });

        var deleteColB = new CardBox { Name = TestSeedFixtures.DeleteCollectionB, IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await deleteColB.SaveAsync();
        await SeedCardWithPrayersAsync(deleteColB.Id, TestSeedFixtures.DeleteCardB, new[]
        {
            ("Throwaway prayer B", "Deleted by Boxes_DeleteCollection_UnassignCards.", false),
        });

        // Standalone throwaway "UITest Delete Target Card" fixture (retained for the seed-consistency guard).
        // Lives at top level (BoxId = 0, "Loose Cards") so it's always visible —
        // user boxes render as collapsed accordion sections on first load and
        // would hide the card from the UI tree.
        await SeedCardWithPrayersAsync(boxId: 0, TestSeedFixtures.DeleteCard, new[]
        {
            ("Throwaway prayer", "Deleted by Cards_DeleteCard_RemovesFromList.", false),
        });

        // ─── Per-test disposable fixtures ──────────────────────────────
        // Convention: a test that taps, expands, mutates, or otherwise
        // depends on a specific card should OWN a dedicated seed fixture
        // named after the consuming test. Do NOT share "UITest Card" —
        // it's a read-only canary; other destructive tests (delete / move)
        // can mutate it, which breaks anyone sharing it. All fixtures below
        // live at BoxId = 0
        // (Loose Cards) so they render flat and are always visible.
        // See Lessons/uitest-per-test-disposable-fixtures.md.

        // Build-95 fallout: recycled-cell BindingContext-stale fixture.
        // "Recycle Big Card" is expanded + deleted by the test; "Recycle
        // Small Card" is the survivor whose cell may be assigned the Big
        // Card's recycled cell after the section's Reset notification.
        // Pre-fix the inner ContentView.Content kept its first-realize
        // BindingContext pointing at Big, so Big's prayer rows continued
        // to render under Small's header. Five prayers is enough for the
        // recycle path; the realize-storm count (50+) only mattered for
        // the BUG-79/80 crash class, which ships in 1.3.1 build 95.
        var recyclePrayers = new (string Title, string Details, bool Answered)[]
        {
            ("Recycle Big Prayer 0", "Filler 0.", false),
            ("Recycle Big Prayer 1", "Filler 1.", false),
            ("Recycle Big Prayer 2", "Filler 2.", false),
            ("Recycle Big Prayer 3", "Filler 3.", false),
            ("Recycle Big Prayer 4", "Filler 4.", false),
        };
        await SeedCardWithPrayersAsync(boxId: 0, "Recycle Big Card", recyclePrayers);

        await SeedCardWithPrayersAsync(boxId: 0, "Recycle Small Card", new[]
        {
            ("Recycle Small Survivor",
             "Should still be the only prayer visible after Big is deleted.", false),
        });

        // ConfirmImportDuplicatesTests: the share's one row matches this card's
        // one prayer, so Confirm Import shows the all-duplicates state.
        await SeedCardWithPrayersAsync(boxId: 0, TestSeedFixtures.ImportSkipsDuplicatesCard, new[]
        {
            (TestSeedFixtures.ImportSkipsDuplicatesPrayer, "Duplicate-skip fixture.", false),
        });

        // PrayerListTests.OneTimeReminder_FutureDate_ShowsOnceOnInReadView edits and saves this prayer.
        await SeedCardWithPrayersAsync(boxId: 0, TestSeedFixtures.ReminderDateCard, new[]
        {
            (TestSeedFixtures.ReminderDatePrayer, "One-time reminder date fixture.", false),
        });

        // Cards_CollectionPicker_Close_KeepsTitleBelowNavBar: opens this card's editor and
        // backs out without saving.
        await SeedCardWithPrayersAsync(boxId: 0, TestSeedFixtures.PickerSafeAreaCard, new[]
        {
            (TestSeedFixtures.PickerSafeAreaPrayer, "Opened by Cards_CollectionPicker_Close_KeepsTitleBelowNavBar.", false),
        });

        // Cards_SaveAndNew_CreatesTwoCardsInCollection: saves two new cards into this empty collection.
        var saveAndNewCol = new CardBox { Name = TestSeedFixtures.SaveAndNewCollection, IsSystem = false, SortOrder = 0, CreatedAt = now, UpdatedAt = now };
        await saveAndNewCol.SaveAsync();
    }

    // The shared suite must not see a PIN card, reminders, or non-default settings, so these run only for the upgrade-gate.sh scripts.
    private static bool IsUpgradeGate => Environment.GetEnvironmentVariable("UPGRADE_GATE") == "1";

    private static async Task SeedUpgradeGateContentAsync()
    {
        var now = DateTime.Now;
        var reminderCard = new PrayerCard { Title = "UpgradeGate Reminders", BoxId = 0, CreatedAt = now, UpdatedAt = now };
        await reminderCard.SaveAsync();

        foreach (var frequency in Enum.GetValues<PrayerFrequency>())
        {
            var prayer = new Prayer
            {
                PrayerCardId = reminderCard.Id,
                Title = $"{frequency} UpgradeGate",
                CanNotify = true,
                PrayerFrequency = frequency,
                NotifyHour = 7,
                NotifyMinute = 30,
                CreatedAt = now,
                UpdatedAt = now,
            };
            if (frequency == PrayerFrequency.Weekly) prayer.NotifyDayOfWeek = 3;
            if (frequency == PrayerFrequency.Monthly) prayer.NotifyDayOfMonth = 15;
            if (frequency is PrayerFrequency.OneTime or PrayerFrequency.Yearly) prayer.NotifyDate = DateTime.Today.AddDays(30);
            await prayer.SaveAsync();
        }

        var confidential = new PrayerCard
        {
            Title = "UpgradeGate Confidential",
            BoxId = 0,
            ProtectionMode = CardProtectionMode.LockedVisible,
            CreatedAt = now,
            UpdatedAt = now,
        };
        await confidential.SaveAsync();
    }

    // Keys and types mirror the MAUI Preferences the native AppPreferences reads (OnboardingComplete is set the same way in PreSeedOnboardingCompleteAsync).
    // Each type is also the element name Android's SharedPreferences XML stores it under.
    internal static readonly (string Key, string Type, string Value)[] UpgradeGateSettings =
    [
        ("AutoModeIntervalSeconds", "int", "45"),
        ("OverdueDayThreshold", "int", "14"),
        ("DefaultNotifyHour", "int", "7"),
        ("DefaultNotifyMinute", "int", "30"),
        ("CollectionsBannerDismissed", "boolean", "true"),
        ("PrayerTimeLandscape", "boolean", "false"),
        ("ShareHandoffPrompted", "boolean", "true"),
        ("OnboardingComplete", "boolean", "true"),
        ("OnboardingStep", "string", "Complete"),
    ];

    private static async Task SeedUpgradeGatePreferencesAsync()
    {
        if (TestConfig.IsAndroid)
        {
            await SeedUpgradeGateSharedPreferencesAsync();
            return;
        }

        var udid = TestConfig.IOSUdid;
        var bundleId = TestConfig.IOSBundleId;
        foreach (var (key, type, value) in UpgradeGateSettings)
        {
            var argument = type switch
            {
                "int" => $"-int {value}",
                "boolean" => value == "true" ? "-bool YES" : "-bool NO",
                _ => $"-string {value}",
            };
            await RunSimctlAsync($"spawn {udid} defaults write {bundleId} {key} {argument}");
        }
    }

    // Runs after PushSeedToDeviceAsync has force-stopped the app, because a running app writes its cached preferences back over the file.
    private static async Task SeedUpgradeGateSharedPreferencesAsync()
    {
        var pkg = TestConfig.AndroidPackage;
        var prefs = $"shared_prefs/{pkg}_preferences.xml";

        var existing = await RunAdbCaptureAsync($"shell run-as {pkg} cat {prefs}");
        string tempPath = Path.Combine(Path.GetTempPath(), $"prayer_prefs_{Guid.NewGuid():N}.xml");
        try
        {
            await File.WriteAllTextAsync(tempPath, MergeSharedPreferences(existing, UpgradeGateSettings));
            await CopyIntoAppDataAsync(tempPath, TestConfig.AndroidTmpPrefsSeedPath, prefs);
        }
        finally
        {
            TryDelete(tempPath);
        }
    }

    // SharedPreferences holds a string as the element's text and every other type in its value attribute.
    internal static string MergeSharedPreferences(
        string xml, IEnumerable<(string Key, string Type, string Value)> settings)
    {
        var document = XDocument.Parse(xml);
        var map = document.Root!;
        foreach (var (key, type, value) in settings)
        {
            map.Elements().Where(e => (string?)e.Attribute("name") == key).Remove();
            object content = type == "string" ? value : new XAttribute("value", value);
            map.Add(new XElement(type, new XAttribute("name", key), content));
        }
        return document.ToString();
    }

    private static async Task SeedCardWithPrayersAsync(int boxId, string cardTitle,
        (string Title, string Details, bool Answered)[] prayers, bool isFavorite = false)
    {
        var now = DateTime.Now;
        var card = new PrayerCard
        {
            Title = cardTitle,
            BoxId = boxId,
            IsFavorite = isFavorite,
            CreatedAt = now,
            UpdatedAt = now,
        };
        await card.SaveAsync();

        foreach (var (title, details, answered) in prayers)
        {
            var prayer = new Prayer
            {
                PrayerCardId = card.Id,
                Title = title,
                Details = details,
                IsAnswered = answered,
                AnsweredAt = answered ? now : null,
                CreatedAt = now,
                UpdatedAt = now,
            };
            await prayer.SaveAsync();
        }
    }

    private static async Task PushSeedToDeviceAsync(string localPath)
    {
        // Per `feedback_android_sqlite_seeding.md`:
        //  1. force-stop the app (else SQLite locks block replacement)
        //  2. adb push to /data/local/tmp (app data dir is restricted to app UID)
        //  3. `run-as` cp into the app's files/prayer_app.db
        //  4. remove any stale WAL/SHM sidecar files so SQLite doesn't merge them
        //     into the freshly seeded DB on next app launch

        var pkg = TestConfig.AndroidPackage;
        var appDb = TestConfig.AndroidAppDbRelativePath;

        await RunAdbAsync($"shell am force-stop {pkg}");

        await CopyIntoAppDataAsync(localPath, TestConfig.AndroidTmpSeedPath, appDb);

        // Remove stale WAL/SHM sidecars — if they linger from a prior run, SQLite
        // will replay them on top of our seed and the baseline is no longer clean.
        await RunAdbAsync($"shell run-as {pkg} rm -f {appDb}-wal {appDb}-shm",
            allowFailure: true);
    }

    // adb cannot write into the app's data folder, so the file is staged where it can and copied in as the app.
    private static async Task CopyIntoAppDataAsync(string localPath, string stagePath, string appPath)
    {
        await RunAdbAsync($"shell rm -f {stagePath}", allowFailure: true);
        await RunAdbAsync($"push \"{localPath}\" {stagePath}");
        await RunAdbAsync($"shell run-as {TestConfig.AndroidPackage} cp {stagePath} {appPath}");
        await RunAdbAsync($"shell rm -f {stagePath}", allowFailure: true);
    }

    private static async Task PushSeedToSimulatorAsync(string localPath)
    {
        //  1. terminate the app so SQLite releases its handle
        //  2. resolve the app's data container via `xcrun simctl get_app_container`
        //  3. File.Copy the seed into <container>/<IOSAppDbRelativePath>
        //  4. remove stale WAL/SHM sidecars so SQLite doesn't replay them on next launch
        //
        // Unlike Android we don't need run-as — simulator container files are
        // directly accessible from the host filesystem.

        var bundleId = TestConfig.IOSBundleId;

        var udid = TestConfig.IOSUdid;

        await RunSimctlAsync($"terminate {udid} {bundleId}", allowFailure: true);

        string? container = await RunSimctlCaptureAsync($"get_app_container {udid} {bundleId} data");
        if (string.IsNullOrWhiteSpace(container))
            throw new InvalidOperationException(
                $"Could not resolve data container for {bundleId}. Is the app installed on simulator {udid}?");

        container = container.Trim();
        var destPath = Path.Combine(container, TestConfig.IOSAppDbRelativePath);
        var destDir = Path.GetDirectoryName(destPath)!;
        Directory.CreateDirectory(destDir);

        File.Copy(localPath, destPath, overwrite: true);

        TryDelete(destPath + "-wal");
        TryDelete(destPath + "-shm");
    }

    /// <summary>Runs an adb command. Throws if adb exits non-zero unless allowFailure is true.</summary>
    private static async Task RunAdbAsync(string arguments, bool allowFailure = false)
    {
        _ = await RunProcessAsync("adb", arguments, allowFailure,
            notFoundHint: "Is Android SDK platform-tools on PATH?");
    }

    /// <summary>Runs an adb command and returns stdout. Throws on non-zero exit.</summary>
    private static async Task<string> RunAdbCaptureAsync(string arguments)
    {
        var (stdout, _) = await RunProcessAsync("adb", arguments,
            allowFailure: false, notFoundHint: "Is Android SDK platform-tools on PATH?");
        return stdout;
    }

    /// <summary>Runs an xcrun simctl command. Throws on non-zero exit unless allowFailure is true.</summary>
    private static async Task RunSimctlAsync(string arguments, bool allowFailure = false)
    {
        _ = await RunProcessAsync("xcrun", "simctl " + arguments, allowFailure,
            notFoundHint: "Are Xcode command-line tools installed?");
    }

    /// <summary>Runs `xcrun simctl &lt;args&gt;` and returns stdout. Throws on non-zero exit.</summary>
    private static async Task<string> RunSimctlCaptureAsync(string arguments)
    {
        var (stdout, _) = await RunProcessAsync("xcrun", "simctl " + arguments,
            allowFailure: false, notFoundHint: "Are Xcode command-line tools installed?");
        return stdout;
    }

    /// <summary>
    /// Launches a process and returns its stdout/stderr. Reads streams before
    /// <c>WaitForExitAsync</c> to avoid pipe-buffer deadlocks on large outputs.
    /// </summary>
    private static async Task<(string stdout, string stderr)> RunProcessAsync(
        string fileName, string arguments, bool allowFailure, string notFoundHint)
    {
        var psi = new ProcessStartInfo(fileName, arguments)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };

        using var proc = Process.Start(psi)
            ?? throw new InvalidOperationException($"Failed to start {fileName}. {notFoundHint}");

        var stdoutTask = proc.StandardOutput.ReadToEndAsync();
        var stderrTask = proc.StandardError.ReadToEndAsync();
        await proc.WaitForExitAsync();
        var stdout = await stdoutTask;
        var stderr = await stderrTask;

        if (proc.ExitCode != 0 && !allowFailure)
            throw new InvalidOperationException(
                $"{fileName} {arguments} failed (exit {proc.ExitCode}).\nstdout: {stdout}\nstderr: {stderr}");

        return (stdout, stderr);
    }

    private static void TryDelete(string path)
    {
        try { if (File.Exists(path)) File.Delete(path); }
        catch { /* best-effort cleanup */ }
    }
}
