# Google Drive Encrypted Backup Setup & Security Architecture

MONITUM V1.1 integrates optional encrypted backup and restore to the user's personal Google Drive (`My Drive/MONITUM Backups/`).

## 1. Privacy & Least-Privilege Authorization

- **Zero Password Handling**: MONITUM never prompts for or stores the user's Google password. Account selection delegates strictly to Android's system `AccountManager.newChooseAccountIntent("com.google")`.
- **Google Identity Services (GIS)**: Authorization uses `Identity.getAuthorizationClient(context)` (`com.google.android.gms:play-services-auth`) rather than legacy `GoogleSignIn`.
- **Minimal OAuth Scope**: Only `https://www.googleapis.com/auth/drive.file` is requested, restricting MONITUM strictly to the `My Drive/MONITUM Backups/` folder and files it creates.
- **Visible User Control**: Backups live in `My Drive/MONITUM Backups/` as `MONITUM_Backup_YYYY-MM-DD_HH-mm-ss.monitum.json` so users can inspect or delete them directly inside Google Drive as well as in MONITUM.

## 2. Client-Side Encryption Specification

All sensitive legal case data, notes, and hierarchy entities are encrypted **before** leaving the device:

1. **Key Derivation**: `PBKDF2WithHmacSHA256`, `600,000` iterations, random `16-byte` `SecureRandom` salt per backup.
2. **Authenticated Encryption**: `AES-256-GCM` (`AES/GCM/NoPadding`), random `12-byte` nonce (IV), `128-bit` authentication tag, AAD bound to `monitum-backup-v<formatVersion>|<schemaVersion>|<createdAt>`.
3. **Envelope Layout (`EncryptedBackupEnvelope`)**: Contains only non-sensitive header counts (`groupCount`, `listCount`, `taskCount`, `subtaskCount`, `createdAt`, `schemaVersion`, `appVersion`) plus salt/IV/ciphertext so pre-restore inspection never exposes case titles or notes without the decryption password.
4. **Automatic Unattended Backup Key Caching**: The user's backup password is encrypted locally under an Android Keystore 256-bit AES-GCM hardware/TEE-backed key (`monitum_drive_backup_pwd_key`) so `WorkManager` periodic backups operate unattended while remaining cross-device recoverable using the same backup password.

## 3. Registering Your OAuth Android Client (Google Cloud Console)

Because Android `AuthorizationClient` validates the app package name and APK signing certificate against Google Cloud Console:

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create or select a project.
2. Enable the **Google Drive API** (`drive.googleapis.com`).
3. Configure the **OAuth consent screen** (add scope `.../auth/drive.file`).
4. Create **Credentials → OAuth client ID → Android**:
   - **Package name**: `com.monitum.app`
   - **Release SHA-1**: `FB:C6:DD:06:6E:70:B1:87:99:24:32:32:65:32:FD:AE:BB:17:FA:70` (`SHA-256: 52:F5:B1:6F:45:18:0F:3B:40:B4:EC:87:08:38:F2:80:3B:89:5D:E3:6C:CA:7D:5B:8C:10:79:B6:04:84:B1:04`)
   - **Debug SHA-1**: `6C:2B:B8:26:4F:78:D6:40:9B:DB:31:F0:E0:2C:32:AA:38:4D:F4:52` (verify anytime via `./gradlew signingReport`)
5. If the OAuth consent screen publishing status is **Testing**, add the owner's Gmail account under **OAuth consent screen → Test users**, otherwise Google rejects authorization immediately after login.
6. Without an Android OAuth client ID matching the installed build's package + SHA-1, Google Play Services returns status code `10` (`DEVELOPER_ERROR`) or `284xx`/`16` post-login, which MONITUM V1.1.2 surfaces with the installed APK's live SHA-1 inside **OAuth 与 Drive API 诊断详情**.

## 4. V1.1.1–V1.1.2 Authorization Flow & Live API Verification

- **Direct GIS Entry & Dual Success Paths**: Tapping **连接并授权 Google Drive** invokes `AuthorizationClient.authorize(...)` directly without blocking on `AccountManager.newChooseAccountIntent`. Path A (`hasResolution() == false`) reads the token immediately; Path B (`hasResolution() == true`) launches the `PendingIntent` once via a `Channel`-backed event stream on the same shared `AuthorizationClient` session instance.
- **HTTP 200 Verification Gate**: Before persisting `DriveAuthState.AUTHORIZED`, `GoogleDriveBackupManager.completeAndVerifyAuthorization` executes `GET https://www.googleapis.com/drive/v3/files?pageSize=1&spaces=drive&fields=files(id,name)` and resolves the Drive user email and `My Drive/MONITUM Backups/` folder ID.
- **Distinct Cancellation vs. Configuration/Revocation**: Post-login OAuth `ApiException`s (e.g., code `10`, `28400..28499`, `12500`, `16` with error message) are reported as `DRIVE_API_UNAVAILABLE` with status diagnostics instead of `"Authorization Canceled"`. `GoogleAuthUtil.clearToken` / `oauth2.googleapis.com/revoke` runs only on explicit user disconnect or a single 401 refresh cycle.
