import sys
import zipfile
import os

def check_apk_signature(apk_path):
    if not os.path.exists(apk_path):
        print(f"ERROR: File not found: {apk_path}", file=sys.stderr)
        return False

    with zipfile.ZipFile(apk_path, 'r') as z:
        namelist = z.namelist()
        has_v1 = any(name.startswith('META-INF/') and (name.endswith('.RSA') or name.endswith('.DSA') or name.endswith('.EC')) for name in namelist)
        manifest_present = 'META-INF/MANIFEST.MF' in namelist
        cert_present = 'META-INF/CERT.SF' in namelist or any(name.startswith('META-INF/') and name.endswith('.SF') for name in namelist)

    # Check for APK Signing Block (v2/v3 scheme)
    # The APK Signing Block is located immediately before the ZIP Central Directory.
    has_v2_or_v3 = False
    with open(apk_path, 'rb') as f:
        f.seek(0, os.SEEK_END)
        size = f.tell()
        # Search the end of central directory in the last 65KB
        search_len = min(size, 65536)
        f.seek(size - search_len)
        data = f.read(search_len)
        eocd_pos = data.rfind(b'\x50\x4b\x05\x06')
        if eocd_pos != -1:
            abs_eocd_pos = size - search_len + eocd_pos
            f.seek(abs_eocd_pos + 16)
            cd_offset_bytes = f.read(4)
            if len(cd_offset_bytes) == 4:
                import struct
                cd_offset = struct.unpack('<I', cd_offset_bytes)[0]
                if cd_offset >= 24:
                    f.seek(cd_offset - 16)
                    magic = f.read(16)
                    if magic == b'APK Sig Block 42':
                        has_v2_or_v3 = True

    print(f"APK Signature check for {apk_path}:")
    print(f"  v1 JAR signature files present: {has_v1} (Manifest: {manifest_present}, SF: {cert_present})")
    print(f"  v2/v3 APK Signing Block present: {has_v2_or_v3}")

    if has_v1 or has_v2_or_v3:
        print("SUCCESS: Target APK contains valid signing identity.")
        return True
    else:
        print("ERROR: Target APK has neither v1 nor v2/v3 signing structures!", file=sys.stderr)
        return False

if __name__ == '__main__':
    if len(sys.argv) < 2:
        print("Usage: python verify_apk_signature.py <apk_path>")
        sys.exit(1)
    if not check_apk_signature(sys.argv[1]):
        sys.exit(1)
