import Testing
import UIKit
@testable import PrayerApp

struct OrientationPolicyTests {
    @Test func padIgnoresSetting() {
        for allow in [true, false] {
            for inSession in [true, false] {
                #expect(OrientationPolicy.supportedOrientations(
                    idiom: .pad, allowLandscape: allow, inSession: inSession) == .allButUpsideDown)
            }
        }
    }

    @Test(arguments: [
        CGSize(width: 440, height: 956), CGSize(width: 956, height: 440), CGSize(width: 466, height: 678),
    ])
    func phoneAndClosedDuoStartInLandscapeWithSetting(screen: CGSize) {
        #expect(OrientationPolicy.orientationAtSessionStart(
            idiom: .phone, screen: screen, allowLandscape: true) == .landscape)
        #expect(OrientationPolicy.orientationAtSessionStart(
            idiom: .phone, screen: screen, allowLandscape: false) == nil)
    }

    @Test(arguments: [
        (UIUserInterfaceIdiom.pad, CGSize(width: 820, height: 1180)),
        (.phone, CGSize(width: 951, height: 669)),
        (.phone, CGSize(width: 669, height: 951)),
    ])
    func padAndOpenDuoStartWhereTheyAre(idiom: UIUserInterfaceIdiom, screen: CGSize) {
        for allow in [true, false] {
            #expect(OrientationPolicy.orientationAtSessionStart(
                idiom: idiom, screen: screen, allowLandscape: allow) == nil)
        }
    }

    @Test func phoneLandscapeOnlyInSessionWithSetting() {
        for allow in [true, false] {
            for inSession in [true, false] {
                let expected: UIInterfaceOrientationMask = allow && inSession ? .allButUpsideDown : .portrait
                #expect(OrientationPolicy.supportedOrientations(
                    idiom: .phone, allowLandscape: allow, inSession: inSession) == expected)
            }
        }
    }
}
