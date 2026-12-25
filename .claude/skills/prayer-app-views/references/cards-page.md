# PrayerCardsPage patterns

## Dynamic Toolbar — PrayerCardsPage Pattern

PrayerCardsPage uses a **single static `ToolbarItem`** whose `Text` and `IconImageSource`
are mutated in `ApplyMultiSelectToolbarState` — not via `SetBinding`. There are no
separate edit/save ToolbarItems with `SetBinding` on this page.

```xml
<!-- XAML: one static item, Clicked event -->
<ToolbarItem Text="More" AutomationId="More"
             IconImageSource="{AppThemeBinding Light=ellipsis_vertical_solid_full.png,
                                               Dark=ellipsis_vertical_solid_full_dark.png}"
             Clicked="OnOverflowTapped" Order="Primary" Priority="0" />
```

```csharp
// Code-behind: mutate Text/Icon in place when multi-select mode changes
private void ApplyMultiSelectToolbarState(PrayerCardsViewModel vm)
{
    var item = ToolbarItems.FirstOrDefault();
    if (item is null) return;
    var isDark = Application.Current?.RequestedTheme == AppTheme.Dark;
    // Semantics first: Android refreshes the a11y description only on a Text/Icon change.
    if (vm.IsMultiSelectMode)
    {
        SemanticProperties.SetDescription(item, "Cancel");
        SemanticProperties.SetHint(item, "Exit multi-select mode");
        item.Text = "Cancel";
        item.IconImageSource = isDark ? "xmark_solid_full_dark.png" : "xmark_solid_full.png";
    }
    else
    {
        SemanticProperties.SetDescription(item, "More actions");
        SemanticProperties.SetHint(item, "Opens a menu with Add Card, Manage Collections, and Select");
        item.Text = "More";
        item.IconImageSource = isDark
            ? "ellipsis_vertical_solid_full_dark.png"
            : "ellipsis_vertical_solid_full.png";
    }
}
```

**Note:** `AutomationId` is never reassigned — MAUI's `BindableProperty` enforces
set-once and throws on mutation. Only `Text`, `IconImageSource`, and
`SemanticProperties` change between modes.

For detail pages with separate Save and "Save +" items bound via `SetBinding` to `SaveCommand` /
`SaveAndNewCommand`, use the pattern in `PrayerCardPage` / `PrayerDetailPage`.

---

## Cards-page expanded subtree — inline IsVisible realization (shape (i), #42)

**Updated 2026-06-27 (#42).** The cards page renders each card's expanded content
(action chips + prayers + Add-prayer) by **inlining the expanded subtree directly
in the cell `DataTemplate`**, gated by `IsVisible="{Binding IsExpanded}"` — eager
realization, hidden (Android visibility GONE) when collapsed. There is **no lazy
realization**: the prior `OnCardBorderLoaded` → `Rebind` → `RealizeExpandedSubtree`
/ `ExpandedSubtreeHost` / `_savedCardRealizedTcs` machinery (and the earlier
`AnimateCardMargin` Rebind cascade) is **retired**.

**Why retired.** The lazy `ExpandedSubtreeHost` realization didn't reliably surface
for off-screen cells — the root cause of the system-card auto-expand bug (#42) and
the #117 chip-realization test failures. Inlining makes the subtree always present,
so setting `ExpandedCardId` reveals the content regardless of cell position. The
"eager realization scroll cliff" (the old PERF-10 concern) was **re-measured
on-device** (Android emulator, 82-card stress, 2026-06-27): eager scroll is modestly
heavier than lazy (~4%→6% janky frames; tail 99th 93→200ms) but acceptable for
typical libraries, and cold-launch is unchanged.

**Current cards-page realization pattern:**
- The card `Margin` (collapsed vs expanded) is a **`DataTrigger` on `IsExpanded`** in
  XAML — not a code-behind margin animation.
- The expanded subtree is a `VerticalStackLayout IsVisible="{Binding IsExpanded}"`
  inlined in the cell template; the action-chips `Grid` keeps its own
  `IsVisible="{Binding ShowActionChips}"` (= `IsExpanded && !IsSystem`).
- `OnCardBorderLoaded` survives **only** to install the iOS (`#if !ANDROID`)
  long-press `TouchBehavior` — it no longer realizes a subtree or rebinds.
- `ScrollToSavedCardAsync` scrolls immediately after `DrainLayoutPassAsync` (the
  Android adapter-snapshot guard — still required); there is no realization signal
  to await.

> **Do not reintroduce** the lazy `ExpandedSubtreeHost` / `RealizeExpandedSubtree`
> pattern — it caused #42/#117 and was deliberately retired with on-device data.

---

## Android Native Gesture Detector (BUG-60)

On Android, MAUI `TapGestureRecognizer` and native `GestureDetector` conflict on the
card header `Grid`. Solution: attach a native `GestureDetector` via `OnCardHeaderLoaded`
and clear the XAML `TapGestureRecognizer` at the native level.

```csharp
private void OnCardHeaderLoaded(object? sender, EventArgs e)
{
#if ANDROID
    if (sender is not Grid grid) return;
    if (grid.Handler is not null)
        AttachNativeCardGestures(grid);
    else
    {
        grid.HandlerChanged -= OnCardHeaderHandlerChanged; // -= first: Loaded can re-fire
        grid.HandlerChanged += OnCardHeaderHandlerChanged;
    }
#endif
}

#if ANDROID
private readonly NativeAttachGuard _cardGestureGuard = new();

private void AttachNativeCardGestures(Grid grid)
{
    if (grid.Handler?.PlatformView is not Android.Views.View nativeView) return;
    if (BindingContext is not PrayerCardsViewModel vm) return;
    if (!_cardGestureGuard.TryMark(nativeView)) return; // one Touch handler per native view
    grid.GestureRecognizers.Clear(); // Remove conflicting MAUI recognizer
    var listener = new CardGestureListener(grid, vm);
    var detector = new GestureDetector(nativeView.Context, listener);
    nativeView.Touch += (s, args) => { args.Handled = detector.OnTouchEvent(args.Event!); };
}
#endif
```

The `CardGestureListener` (`SimpleOnGestureListener` subclass) handles
`OnSingleTapUp` (tap to expand/toggle selection) and `OnLongPress` (enter multi-select).

`Loaded` re-fires on every re-attach (resume, scroll recycle), so both guards are required: without them each re-attach stacks another `Touch` handler and one tap fires N times (#360: N PIN popups on a Locked card). TagDetailPage's swatch uses the same `NativeAttachGuard` (`PrayerApp/Helpers/NativeAttachGuard.cs`).

---

## CardsOverflowPopup — CT.Maui Detached Resource Tree

CT.Maui v14 Popups run in a **detached visual tree** that does not inherit
`App.Resources`. Every `StaticResource` lookup for `Colors.xaml` tokens returns null,
causing all `AppThemeBinding` to silently fall back to defaults (stuck "light").

**Fix:** Explicitly merge `Colors.xaml` into the Popup's own `Resources`. Also use
`PopupOptions { Shape = null }` to suppress the default white `RoundRectangle` frame —
the inner `Border` owns the themed surface.

```xml
<!-- CardsOverflowPopup.xaml -->
<toolkit:Popup BackgroundColor="Transparent">
    <toolkit:Popup.Resources>
        <ResourceDictionary>
            <ResourceDictionary.MergedDictionaries>
                <ResourceDictionary Source="../../Resources/Styles/Colors.xaml" />
            </ResourceDictionary.MergedDictionaries>
        </ResourceDictionary>
    </toolkit:Popup.Resources>
    <Border BackgroundColor="{AppThemeBinding Light={StaticResource CardLight}, Dark={StaticResource CardDark}}">
        <!-- Content -->
    </Border>
</toolkit:Popup>
```

```csharp
// Code-behind: suppress default frame, show popup
var options = new PopupOptions { Shape = null };
await this.ShowPopupAsync(new CardsOverflowPopup(vm), options, CancellationToken.None);
```

`PrayersOverflowPopup` uses the same merge and `Shape = null`. The onboarding,
`ColorPickerPopup`, and Confidential prompt popups do not merge `Colors.xaml`.

---

## ScrollTo — Drain Layout Pass First (Android)

Calling `CollectionView.ScrollTo` while the Android adapter snapshot is stale throws
`IllegalArgumentException: Invalid target position`. Yield two dispatcher ticks before
scrolling via `Dispatcher.DrainLayoutPassAsync()` (`Helpers/DispatcherExtensions.cs`).

```csharp
// PrayerCardsPage.xaml.cs
private async Task ScrollToSavedCardAsync(PrayerCardsViewModel vm, PrayerCardViewModel card)
{
    await Dispatcher.DrainLayoutPassAsync(); // Two dispatcher ticks — drains in-flight layout
    try
    {
        var section = vm.BoxSections.FirstOrDefault(s => s.Contains(card));
        if (section != null)
            cardCollection.ScrollTo(card, section, ScrollToPosition.Center, animate: true);
        else
            cardCollection.ScrollTo(card, position: ScrollToPosition.Center, animate: true);

        SemanticScreenReader.Announce($"New card: {card.Title}");
    }
    catch (Exception ex)
    {
        Diagnostics.ResolveLog()?.Log("PrayerCardsPage.ScrollToSavedCardAsync", ex);
    }
}
// The highlight fade runs separately in FadeHighlightAfterDelayAsync.
```

Also use `DrainLayoutPassAsync` before `Entry.Focus()` after a Shell push (BUG-70 family).
