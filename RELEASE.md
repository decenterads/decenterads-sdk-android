# Releasing

A release is one tag. CI does the rest.

## Steps

1. Set the version in `version.properties` (`sdk.version=1.2.0`).
2. Add a `## [1.2.0] - YYYY-MM-DD` section to `CHANGELOG.md`; update the version in `README.md` (first line and
   dependency lines).
3. Check locally:

   ```bash
   ./gradlew :sdk:testDebugUnitTest :sdk:assembleRelease :demo:assembleDebug
   python3 scripts/release_check.py --aar sdk/build/outputs/aar/sdk-release.aar
   ```

4. Commit, then tag and push: `git tag v1.2.0 && git push origin v1.2.0`.
5. `.github/workflows/release.yml` then:
   - fails if the tag differs from `version.properties` or the release check fails;
   - runs the tests, builds the AAR, signs the Maven publication;
   - uploads it to Maven Central (`com.decenterads:decenterads-sdk:1.2.0`);
   - creates a GitHub release with `decenterads-sdk-1.2.0.aar` and the CHANGELOG section.
6. JitPack builds the tag by itself on the first request (`jitpack.yml`).

## One-time setup

| What | Where |
|---|---|
| Maven Central namespace `com.decenterads` | [central.sonatype.com](https://central.sonatype.com) -> Namespaces; verify with a DNS TXT record on decenterads.com |
| Central Portal user token | GitHub secrets `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` |
| GPG key for signing | `gpg --full-generate-key`, then `gpg --armor --export-secret-keys <id>` -> secret `SIGNING_KEY`, its passphrase -> `SIGNING_PASSWORD`; publish the public key: `gpg --keyserver keys.openpgp.org --send-keys <id>` and commit it as `keys/public-gpg.asc` |
| Repository URL | `pom.url` / `scm` in `sdk/build.gradle.kts` and the JitPack line in `README.md` assume `github.com/decenterads/decenterads-sdk-android` |

Without the Maven secrets the release still builds, tests and creates the GitHub release; only the Maven Central
upload is skipped. Never commit a private key: the release check fails on one.
