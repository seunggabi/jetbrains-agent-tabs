package seunggabi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SetupTest {
  @Test void tabbingDomainIsTheRunningIde() {
    assertEquals("com.jetbrains.pycharm", Setup.bundleId(
        "<dict>\n  <key>CFBundleName</key>\n  <string>PyCharm</string>\n  <key>CFBundleIdentifier</key>\n  <string>com.jetbrains.pycharm</string>"));
    assertEquals("com.jetbrains.intellij.ce", Setup.bundleId("<key>CFBundleIdentifier</key><string>com.jetbrains.intellij.ce</string>"));
    assertEquals("com.jetbrains.intellij", Setup.bundleId(null), "no Info.plist: IDEA");
    assertEquals("com.jetbrains.intellij", Setup.bundleId("<dict></dict>"));
  }
}
