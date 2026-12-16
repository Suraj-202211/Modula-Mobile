import os
import json
import urllib.request
import urllib.error

TOKEN = os.environ.get('GITHUB_TOKEN') or os.environ.get('GH_TOKEN')
if not TOKEN:
    raise RuntimeError("Missing GITHUB_TOKEN or GH_TOKEN environment variable.")
REPO = 'Suraj-202211/Modula-Mobile'
TAG = 'v1.0.26'
RELEASES_DIR = r'd:\modula-mobile\releases'
PATCHES_DIR = os.path.join(RELEASES_DIR, 'patches')

headers = {
    'Authorization': f'Bearer {TOKEN}',
    'User-Agent': 'ModulaUpdater',
    'Accept': 'application/vnd.github.v3+json'
}

def get_release():
    url = f'https://api.github.com/repos/{REPO}/releases/tags/{TAG}'
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req) as resp:
        return json.loads(resp.read().decode('utf-8'))

def delete_asset(asset_id):
    url = f'https://api.github.com/repos/{REPO}/releases/assets/{asset_id}'
    req = urllib.request.Request(url, headers=headers, method='DELETE')
    try:
        with urllib.request.urlopen(req) as resp:
            print(f"Deleted asset {asset_id}: status {resp.status}")
    except urllib.error.HTTPError as e:
        print(f"Failed to delete asset {asset_id}: {e}")

def upload_asset(upload_url_template, file_path, name, content_type='application/octet-stream'):
    upload_url = upload_url_template.split('{')[0] + f"?name={name}"
    file_size = os.path.getsize(file_path)
    print(f"Uploading {name} ({file_size} bytes) to {upload_url}...")
    
    with open(file_path, 'rb') as f:
        data = f.read()
        
    upload_headers = {
        'Authorization': f'Bearer {TOKEN}',
        'User-Agent': 'ModulaUpdater',
        'Content-Type': content_type,
        'Content-Length': str(file_size)
    }
    req = urllib.request.Request(upload_url, data=data, headers=upload_headers, method='POST')
    with urllib.request.urlopen(req) as resp:
        res = json.loads(resp.read().decode('utf-8'))
        print(f"Successfully uploaded {name} (ID: {res['id']})")
        return res

def main():
    rel = get_release()
    print(f"Found release {rel['tag_name']} (ID: {rel['id']})")
    upload_url = rel['upload_url']
    
    # 1. Check existing assets
    existing = {a['name']: a['id'] for a in rel['assets']}
    print("Current assets:", existing)
    
    # 2. Upload patch-1.0.24-to-1.0.26.patch
    patch_file = os.path.join(PATCHES_DIR, 'patch-1.0.24-to-1.0.26.patch')
    if 'patch-1.0.24-to-1.0.26.patch' in existing:
        delete_asset(existing['patch-1.0.24-to-1.0.26.patch'])
    upload_asset(upload_url, patch_file, 'patch-1.0.24-to-1.0.26.patch')
    
    # 3. Upload new release.json
    manifest_file = os.path.join(RELEASES_DIR, 'release.json')
    if 'release.json' in existing:
        delete_asset(existing['release.json'])
    upload_asset(upload_url, manifest_file, 'release.json', content_type='application/json')
    
    # 4. Generate & upload updated patches.json
    with open(manifest_file, 'r', encoding='utf-8') as f:
        mf = json.load(f)
    patches_index_data = mf.get('patch_index', {'schemaVersion': 1, 'patches': []})
    patches_json_path = os.path.join(RELEASES_DIR, 'patches.json')
    with open(patches_json_path, 'w', encoding='utf-8') as f:
        json.dump(patches_index_data, f, indent=2)
    if 'patches.json' in existing:
        delete_asset(existing['patches.json'])
    upload_asset(upload_url, patches_json_path, 'patches.json', content_type='application/json')
    
    # 5. Upload true signed ModulaMobile.apk (version 1.0.26)
    apk_26 = os.path.join(RELEASES_DIR, 'ModulaMobile-1.0.26.apk')
    if 'ModulaMobile.apk' in existing:
        delete_asset(existing['ModulaMobile.apk'])
    upload_asset(upload_url, apk_26, 'ModulaMobile.apk', content_type='application/vnd.android.package-archive')
    
    print("\nALL RELEASE ASSETS SYNCHRONIZED SUCCESSFULLY!")

if __name__ == '__main__':
    main()
