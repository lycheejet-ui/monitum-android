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
   - **Release SHA-1**: `fbc6dd066e70b187992432326532fdaebb17fa70` (or your release keystore's SHA-1 via `keytool -list -v -keystore <your-keystore>`)
   - **Debug SHA-1**: obtain from `~/.android/debug.keystore` via:
     ```bash
     keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
     ```
5. Without an Android OAuth client ID matching the installed build's package + SHA-1, Google Play Services returns status code `10` (`DEVELOPER_ERROR`), which MONITUM catches cleanly and surfaces with instructions in the Backup UI.

## 4. V1.1.1 Authorization State Machine & Token Lifecycle

- **Strict Authentication vs. Authorization Separation**: Selecting a Google account sets the selected email and transitions to `DRIVE_AUTH_PENDING`; only after `AuthorizationClient` confirms the `drive.file` scope with a non-blank token does the state become `AUTHORIZED`.
- **Distinct Cancellation vs. Revocation**: User cancellation during account picker or Drive consent maps to `AUTH_CANCELED` or `DRIVE_AUTH_CANCELED` and never triggers `revokeAccess()`. `revokeAccess()` (`GoogleAuthUtil.clearToken`) is called strictly on an explicit user Disconnect or single 401 token invalidation retry.
- **Folder Probe & Recovery**: Before uploading or listing backups, MONITUM verifies the cached `driveBackupFolderId` via `GET /drive/v3/files/<id>?fields=id,trashed` and automatically recreates `My Drive/MONITUM Backups/` if the user deleted or trashed it in Drive.
