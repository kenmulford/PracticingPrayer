using System.Xml.Linq;
using PrayerApp.UITests.Infrastructure;
using Xunit;

namespace PrayerApp.UITests.Tests;

/// <summary>
/// The Android upgrade gate's write into the MAUI SharedPreferences file. Runs with no emulator or Appium.
/// </summary>
[Trait("Category", "Unit")]
public class UpgradeGatePreferencesTests
{
    private const string ShippedPreferences = """
        <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
        <map>
            <int name="AutoModeIntervalSeconds" value="30" />
            <boolean name="FirstRun" value="false" />
            <string name="ExpandedSectionIds"></string>
        </map>
        """;

    [Fact]
    public void MergeSharedPreferences_WritesTheGateSettingsWithTheirTypes_AndKeepsTheOtherKeys()
    {
        var merged = XDocument.Parse(
            TestDataSeed.MergeSharedPreferences(ShippedPreferences, TestDataSeed.UpgradeGateSettings));

        var entries = merged.Root!.Elements()
            .Select(e => $"{e.Name} {(string?)e.Attribute("name")}={(string?)e.Attribute("value") ?? e.Value}")
            .Order(StringComparer.Ordinal);

        Assert.Equal(new[]
        {
            "boolean CollectionsBannerDismissed=true",
            "boolean FirstRun=false",
            "boolean OnboardingComplete=true",
            "boolean PrayerTimeLandscape=false",
            "boolean ShareHandoffPrompted=true",
            "int AutoModeIntervalSeconds=45",
            "int DefaultNotifyHour=7",
            "int DefaultNotifyMinute=30",
            "int OverdueDayThreshold=14",
            "string ExpandedSectionIds=",
            "string OnboardingStep=Complete",
        }, entries);
    }
}
