# Releasing LastTap

Pushing a `v*` tag runs [`release.yml`](../.github/workflows/release.yml): it runs the tests, builds the APK, signs it with
the release key and publishes it. It stops before the build if a secret is missing, and before publishing if the APK is
signed with a debug key or if `README.md` or `SECURITY.md` has a different fingerprint.

## Set up the release key

Once, in a folder outside the repo:

1. Make the key. `keytool` is part of the JDK. It asks for one new password, which protects the keystore and the key in it.
   Keep the alias, the build looks for `lasttap`.

   ```text
   keytool -genkeypair -alias lasttap -keyalg RSA -keysize 4096 -validity 10000 -storetype PKCS12 -keystore lasttap-release.keystore -dname "CN=LastTap"
   ```

2. Keep a backup of the file and the password somewhere other than GitHub, which never shows a secret again. If the key is
   lost, there are no more updates: everyone has to uninstall LastTap and install a build signed with a new key.

3. Turn the file into one line of text.

   | System | Command |
   |---|---|
   | Linux | `base64 -w0 lasttap-release.keystore` |
   | macOS | `base64 -i lasttap-release.keystore` |
   | Windows (PowerShell) | `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\lasttap-release.keystore"))` |

4. Add two repository secrets under **Settings → Secrets and variables → Actions**.

   | Secret | Value |
   |---|---|
   | `RELEASE_KEYSTORE_BASE64` | the text from step 3 |
   | `RELEASE_KEYSTORE_PASSWORD` | the password from step 1 |

5. Publish the fingerprint. This command shows it in the `SHA256:` line:

   ```text
   keytool -list -v -keystore lasttap-release.keystore
   ```

   Put it into `README.md` and `SECURITY.md` in lower case and without the colons, the way `apksigner` prints it.

## Local builds

`./gradlew assembleRelease` signs with your debug key. To sign with the release key, set `RELEASE_KEYSTORE_FILE` to the full
path of the keystore and `RELEASE_KEYSTORE_PASSWORD` to its password. Setting only one of them is an error.
