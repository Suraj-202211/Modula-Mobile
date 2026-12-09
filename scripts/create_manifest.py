import argparse
import hashlib
import json
import os
import sys

parser = argparse.ArgumentParser(description="Generate release.json manifest")
parser.add_argument("version", help="Release version (e.g. 1.0.2)")
parser.add_argument("apk_name", help="APK filename")
parser.add_argument("patch_name", nargs="?", default=None, help="Patch filename or 'none'")
parser.add_argument("repo", nargs="?", default="unknown/repo", help="GitHub repository (owner/repo)")
parser.add_argument("old_apk_path", nargs="?", default=None, help="Previous APK path")
parser.add_argument("old_version_code_arg", nargs="?", default=None, help="Previous APK versionCode")
parser.add_argument("--version-code", required=True, type=int, help="Target APK versionCode (positive integer)")
args = parser.parse_args()

if args.version_code <= 0:
    print(f"Error: --version-code must be a positive integer, got {args.version_code}", file=sys.stderr)
    sys.exit(1)

version = args.version
apk_name = args.apk_name
patch_name = args.patch_name
repo = args.repo
old_apk_path = args.old_apk_path
old_version_code_arg = args.old_version_code_arg
version_code = args.version_code

def sha256(path):
    h = hashlib.sha256()
    if not path or not os.path.exists(path):
        return None
    with open(path, 'rb') as f:
        while chunk := f.read(1024 * 1024):
            h.update(chunk)
    return h.hexdigest()

patch_exists = patch_name is not None and patch_name != "none" and os.path.exists(patch_name)

new_apk_sha = sha256(apk_name)

# Our RemoteData structure
manifest = {
    'code': version_code,
    'version': version,
    'channel': 'stable',
    'created_at': "2026-08-08T00:00:00Z", # Placeholder timestamp
    'files': [
        {
            'file_name': f"Modula Mobile v{version}",
            'uri': f'https://github.com/{repo}/releases/download/v{version}/{apk_name}',
            'arch': "all",
            'size': os.path.getsize(apk_name) if os.path.exists(apk_name) else 0,
            'apk_sha256': new_apk_sha
        }
    ],
    'default_body': {
        'language': 'en',
        'markdown': f'# Modula Mobile v{version}\n\n* Reduced launcher startup time\n* Improved Mesa renderer compatibility\n* Added dynamic RAM allocation\n* Enabled bsdiff delta updates'
    },
    'bodies': []
}

if patch_exists:
    manifest['files'][0]['patch_uri'] = f'https://github.com/{repo}/releases/download/v{version}/{patch_name}'
    manifest['files'][0]['patch_size'] = os.path.getsize(patch_name)
    manifest['files'][0]['patch_sha256'] = sha256(patch_name)
    manifest['files'][0]['patch_to_sha256'] = new_apk_sha
    manifest['files'][0]['patch_to_version_code'] = version_code
    
    if old_apk_path and os.path.exists(old_apk_path):
        manifest['files'][0]['patch_from_sha256'] = sha256(old_apk_path)

    # Determine old version code
    old_version_code = None
    if old_version_code_arg and old_version_code_arg.strip().isdigit():
        old_version_code = int(old_version_code_arg.strip())
    else:
        try:
            old_v = patch_name.split('_to_')[0].replace('launcher-v', '')
            old_parts = old_v.split('.')
            if len(old_parts) >= 3:
                old_version_code = int(old_parts[-1])
            else:
                old_numeric = ''.join(filter(str.isdigit, old_v))
                old_version_code = int(old_numeric) if old_numeric else 1
        except:
            old_version_code = 1

    manifest['files'][0]['patch_from_version_code'] = old_version_code
    manifest['files'][0]['patch_for_version_code'] = old_version_code  # backwards compatibility

with open('release.json', 'w', encoding='utf-8') as f:
    json.dump(manifest, f, indent=2, ensure_ascii=False)

print('release.json generated')

