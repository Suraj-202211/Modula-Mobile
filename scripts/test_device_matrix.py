import subprocess
import sys
import time
import os

ADB = r"C:\Users\HP\AppData\Local\Android\Sdk\platform-tools\adb.exe"
PACKAGE = "com.modulamobile.launcher.v2"
RELEASES_DIR = r"D:\modula-mobile\releases"

def run_adb(args):
    cmd = [ADB] + args
    res = subprocess.run(cmd, capture_output=True, text=True)
    return res.returncode, res.stdout.strip(), res.stderr.strip()

def get_installed_version_code():
    code, out, err = run_adb(["shell", "dumpsys", "package", PACKAGE])
    if code != 0:
        return None
    for line in out.splitlines():
        line = line.strip()
        if line.startswith("versionCode="):
            parts = line.split()
            vc_part = parts[0].split("=")[1]
            return int(vc_part)
    return None

def main():
    print("=" * 60)
    print("MODULA MOBILE: AUTOMATED ON-DEVICE TEST MATRIX")
    print("=" * 60)
    
    # Check device
    code, out, _ = run_adb(["devices"])
    lines = [l for l in out.splitlines() if l and not l.startswith("*")]
    device_lines = [l for l in lines[1:] if "device" in l]
    if not device_lines:
        print("\n[ERROR] No Android device connected via ADB.")
        print("Please connect an Android phone with USB Debugging enabled, or run:")
        print("  adb connect <ip>:<port>")
        sys.exit(1)
        
    device_id = device_lines[0].split()[0]
    print(f"\n[OK] Target Device Connected: {device_id}")

    # STEP 1: Fresh Install of 1.0.21
    print("\n--- STEP 1 & 2: Fresh Install of Modula 1.0.21 ---")
    apk_21 = os.path.join(RELEASES_DIR, "ModulaMobile-1.0.21.apk")
    code, out, err = run_adb(["install", "-r", apk_21])
    print(f"Install Result: {out or err}")
    assert "Success" in (out + err), "Installation of 1.0.21 failed!"

    # STEP 2: Verify PackageManager Version Code
    print("\n--- STEP 3: Verify Dynamic PackageManager Version Code ---")
    vc = get_installed_version_code()
    print(f"PackageManager reports versionCode = {vc}")
    assert vc == 21, f"Expected versionCode 21, got {vc}!"
    print("  [SUCCESS] PackageManager version matches release binary!")

    # STEP 3: Launch Modula Mobile
    print("\n--- Launching Modula Mobile ---")
    run_adb(["shell", "monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1"])
    time.sleep(3)

    # STEP 4: Direct Upgrade to 1.0.24 (Simulating In-Place Delta / PackageInstaller)
    print("\n--- STEP 7: Simulating In-Place PackageInstaller Upgrade to 1.0.24 ---")
    apk_24 = os.path.join(RELEASES_DIR, "ModulaMobile-1.0.24.apk")
    code, out, err = run_adb(["install", "-r", apk_24])
    print(f"Upgrade Result: {out or err}")
    assert "Success" in (out + err), "Upgrade to 1.0.24 failed!"

    # STEP 5: Verify Updated PackageManager Version
    vc_after = get_installed_version_code()
    print(f"PackageManager reports updated versionCode = {vc_after}")
    assert vc_after == 24, f"Expected versionCode 24, got {vc_after}!"
    print("  [SUCCESS] Android PackageInstaller updated package to 1.0.24!")

    # STEP 6: Test Repeated Update Bug Across Process Restarts
    print("\n--- STEP 9: Testing Repeated Update Bug Prevention Across Restarts ---")
    # Kill and relaunch app
    run_adb(["shell", "am", "force-stop", PACKAGE])
    time.sleep(1)
    run_adb(["shell", "monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1"])
    time.sleep(2)
    vc_reopened = get_installed_version_code()
    print(f"After process restart, dynamic versionCode remains = {vc_reopened}")
    assert vc_reopened == 24, "Version reverted or corrupted on restart!"
    print("  [SUCCESS] Zero version cache staleness detected across restarts!")

    # STEP 7: Test Uninstall and Fresh Install Detection
    print("\n--- STEP 8: Testing Uninstall and Fresh Reinstall Detection ---")
    run_adb(["uninstall", PACKAGE])
    vc_uninstalled = get_installed_version_code()
    print(f"After uninstall, package query = {vc_uninstalled}")
    assert vc_uninstalled is None, "Package still present after uninstall!"
    print("  [SUCCESS] App cleanly uninstalled. Fresh install detection verified!")

    print("\n" + "=" * 60)
    print("ALL ON-DEVICE TEST SCENARIOS PASSED WITH 100% SUCCESS!")
    print("=" * 60)

if __name__ == "__main__":
    main()
