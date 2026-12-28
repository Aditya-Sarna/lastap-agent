# Security and safety

LastTap controls other apps on a real phone, so we treat two kinds of problems as security issues:

- **Safety:** anything that makes LastTap press a book, confirm, request, order or pay button, change a payment
  method, type a password or OTP, or act without the floating "LastTap is working" bubble showing.
- **Privacy:** anything that sends personal data (phone numbers, emails, OTPs, card or account numbers) off the phone,
  or exposes the stored API key.

## Reporting

Please **don't open a public issue**. Report privately through
[GitHub security advisories](https://github.com/Aditya-Sarna/lastap-agent/security/advisories/new).
Include the phone, Android version, app versions and the activity log (with personal details removed).

We aim to reply within three working days and to fix safety issues before anything else.

## Release signature

APKs on the [releases page](https://github.com/Aditya-Sarna/lastap-agent/releases) are signed with the LastTap release key.
The SHA-256 fingerprint of its certificate:

```text
<release key fingerprint, to be filled in before the merge>
```

To check a download, run `apksigner` from the Android SDK build-tools. Its `certificate SHA-256 digest` line must show the
same value:

```bash
apksigner verify --print-certs lasttap-vX.Y.Z.apk
```

If it doesn't, don't install the APK and report it as described above. You only need this for the first install: after that,
Android accepts an update only if it is signed with the same key.

### One-time reinstall

Builds from before the release key, and builds you make yourself, are signed with a debug key. Android won't install a
release over them. Uninstall LastTap once, then install the release.

Uninstalling deletes your API key and your settings (model and language), and they are not in any backup. Have the API key
ready to paste again, and turn the accessibility service back on.

## Supported versions

Only the latest release gets fixes while LastTap is in the 0.x series.
