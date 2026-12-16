# OTA Release Manifest Ed25519 Signing & Key Rotation Strategy

## 1. Trust Chain Overview
- **Signed artifacts**: `release.json` (`release.json.sig`) and `patches.json` (`patches.json.sig`).
- **Domain-separated exact-byte signing**: `scripts/sign_manifest.py` computes the SHA-256 digest of each manifest file and signs the domain-separated payload `MODULA-OTA-MANIFEST-V1\n<target>\n` + exact manifest bytes (binding `"release.json"` vs `"patches.json"` cryptographically inside the Ed25519 signature).
- **Signer script path**: The authoritative script lives at `scripts/sign_manifest.py` in the repository root. In `.github/workflows/release.yml`, the `publish-release` job checks out the trusted commit under `path: trusted-tooling`, so CI invokes the same file via `trusted-tooling/scripts/sign_manifest.py`.
- **Fail-closed Android verification**: `UpdateChecker` downloads the exact manifest bytes and corresponding `.sig` envelope, verifies the envelope schema (`schemaVersion == 1`, `algorithm == "Ed25519"`), target binding (`"release.json"` vs `"patches.json"`), pinned `keyId`, revocation/version-bound policy (`minVersionCode` / `maxVersionCode`), SHA-256 digest, and Ed25519 signature (via Google Tink `Ed25519Verify`, compatible with Android API 26+ / Android 10) **before** parsing any manifest JSON.
- **No private keys in repository or app**: Only public keys are pinned in `ManifestTrustPolicy.PINNED_KEYS`. Private keys live strictly in GitHub Secrets inside the `production-release` protected environment (`MODULA_MANIFEST_ED25519_PRIVATE_KEY` and `MODULA_MANIFEST_KEY_ID`).

## 2. Initial Provisioning
1. Generate a keypair outside the repository (e.g., into `D:\modula-keys\manifest-2026-k1.key`):
   ```powershell
   python scripts/sign_manifest.py generate --key-id modula-ota-2026-k1 --private-out D:\modula-keys\manifest-2026-k1.key
   ```
2. Upload the private key to GitHub Actions secrets (`production-release` environment or repository secrets):
   - `MODULA_MANIFEST_ED25519_PRIVATE_KEY` = contents of `D:\modula-keys\manifest-2026-k1.key`
   - `MODULA_MANIFEST_KEY_ID` = `modula-ota-2026-k1`
3. Add the printed `PinnedManifestKey` entry to `ManifestTrustPolicy.PINNED_KEYS` in `ManifestTrustPolicy.kt` and commit/release.

## 3. Routine Key Rotation (Zero-Downtime)
1. **Generate the new keypair** (`modula-ota-2027-k2`) outside the repo.
2. **Pin the new public key alongside the old one** in `ManifestTrustPolicy.PINNED_KEYS`:
   - Keep `modula-ota-2026-k1` as `ManifestKeyStatus.RETIRED_VERIFY_ONLY` with an explicit `maxVersionCode` ceiling (the last `versionCode` signed by `k1`, e.g., `maxVersionCode = 10`) so older manifests remain verifiable while `k1` cannot authorize any release above `10`.
   - Add `modula-ota-2027-k2` with `status = ManifestKeyStatus.ACTIVE` and `minVersionCode = 11` (the next release `versionCode`).
3. **Release a transition build** signed with `modula-ota-2026-k1` (with `versionCode <= 10`) that includes `modula-ota-2027-k2` in `PINNED_KEYS`.
4. **Switch GitHub Secrets** (`MODULA_MANIFEST_ED25519_PRIVATE_KEY` and `MODULA_MANIFEST_KEY_ID`) to `modula-ota-2027-k2` for subsequent releases (`versionCode >= 11`).

## 4. Emergency Key Revocation & Limitations
1. Immediately replace `MODULA_MANIFEST_ED25519_PRIVATE_KEY` and `MODULA_MANIFEST_KEY_ID` in GitHub Secrets with a fresh keypair (`k_new`).
2. Mark the compromised `keyId` as `ManifestKeyStatus.REVOKED` in `ManifestTrustPolicy.PINNED_KEYS` and set `minVersionCode` on `k_new` above the highest `versionCode` ever signed by the compromised key.
3. **Important limitation for already-installed clients**: Marking a key `REVOKED` in `PINNED_KEYS` takes effect immediately **for app builds containing the updated `ManifestTrustPolicy`**. Already-installed older builds still carry the older pinned key table and will continue to trust the compromised key until updated (though `ApkInstallGate` still blocks any APK not signed by the separate Android APK signing key in `APPROVED_PRODUCTION_FINGERPRINTS`).
4. **Recovery path**: If an uncompromised backup/next key (`k_next`) was already pre-pinned in existing builds, sign the emergency update with `k_next` so existing clients auto-update onto the revoked-key build; if no uncompromised key is trusted by older builds, distribute the updated APK via direct download/install signed by the approved production APK keystore.
