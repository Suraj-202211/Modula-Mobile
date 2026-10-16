import os
import xml.etree.ElementTree as ET

test_dir = r"D:\modula-mobile\native-launcher\ZalithLauncher\build\test-results\testDebugUnitTest"
total_tests = 0
total_failures = 0
total_errors = 0
total_skipped = 0

print("=" * 60)
print("TEST RESULTS SUMMARY")
print("=" * 60)

for f in sorted(os.listdir(test_dir)):
    if f.endswith(".xml"):
        tree = ET.parse(os.path.join(test_dir, f))
        root = tree.getroot()
        name = root.get("name", f)
        tests = int(root.get("tests", 0))
        failures = int(root.get("failures", 0))
        errors = int(root.get("errors", 0))
        skipped = int(root.get("skipped", 0))
        
        total_tests += tests
        total_failures += failures
        total_errors += errors
        total_skipped += skipped
        
        status = "PASSED" if (failures == 0 and errors == 0) else "FAILED"
        print(f"[{status}] {name}: {tests} tests, {failures} fail, {errors} err, {skipped} skip")

print("=" * 60)
print(f"TOTAL: {total_tests} executed | {total_failures} failures | {total_errors} errors | {total_skipped} skipped")
print("=" * 60)
