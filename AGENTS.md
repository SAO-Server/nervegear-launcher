# NerveGear Launcher — Agent Guidelines

## Repository & Branch Workflow

- **Repository**: `SAO-Server/nervegear-launcher` (custom SAO OATH launcher forked from HMCL `v3.17.0.361`).
- **Development branch**: `dev`. Create short-lived task branches from `origin/dev`, verify locally and via CI, and merge back into `dev` via pull request.
- **Release branch**: `main` is protected for production releases. Never push directly to `main`, never force-push, and never bypass CI checks.

## Build & Verification Entry Points

- **Toolchain**: Java `17.0.21` configured in [mise.toml](mise.toml) (JavaFX dependencies are resolved automatically by `JavaFXUtils` when using non-JFX JDKs, and CI builds with Liberica JDK 17 `jdk+fx`).
- **Checks**: `mise run check` -> `./gradlew checkstyle checkTranslations compileTestJava --no-daemon --console=plain`
- **Tests**: `mise run test` -> `./gradlew test --no-daemon --console=plain` (JavaFX toolkit / `xvfb-run` and symlink support required; full suite runs in [Java CI](.github/workflows/gradle.yml) on Ubuntu).
- **Full build**: `mise run build` -> `./gradlew build --no-daemon --console=plain` (outputs `HMCL/build/libs/NerveGear-Launcher-*.jar`, `.exe`, `.sh`, `.deb` and checksums).
- **Headless / off-screen UI tests**: Pass `-Djava.awt.headless=true` (and `xvfb-run --auto-servernum` on Linux CI); test fixtures use `<parent>/<repo>-test-fixtures` and must never touch real player directories.

## Cross-Repo Handoff & Security Boundaries

- **ARGUS ID (`Wanzho/sao-auth`)**: Keep account endpoints, launch-ticket `.sao-launch-ticket.json` (`0600` owner-only) handoff, social protocol 2 ([SOCIAL-PROTOCOL.md](SOCIAL-PROTOCOL.md) / [SOCIAL-SERVICE.md](SOCIAL-SERVICE.md)), and error codes synchronized. Never log passwords, access tokens, launch tickets, or request bodies.
- **Modpack & Release (`SAO-Server/sao-pack-oath` / `SAO-Server/release-pipelines`)**: Pack/update hashes and Ed25519 release metadata follow [SAO-UPDATES.md](SAO-UPDATES.md). Keep Ed25519 private signing keys, `MICROSOFT_AUTH_ID`, `CURSEFORGE_API_KEY`, and `HMCL_SIGNATURE_KEY` strictly outside the repository.
- **Navigation**: See [README.md](README.md), [SAO-PLAN.md](SAO-PLAN.md), and [SAO-UPDATES.md](SAO-UPDATES.md).

## HMCL GPLv3 Compliance

- Retain [LICENSE](LICENSE) (GPLv3) and upstream HMCL copyright notices in source headers and the About UI.
- Preserve NerveGear branding, independent numeric `saoVersion` / artifact names (`NerveGear-Launcher`), and isolated user data directory (`.sao-oath-launcher`).
- Keep all launcher modifications public under GPLv3 + HMCL's additional terms.

---

# Java Code Style Requirements

These rules apply to all Java code written or modified in this repository.

## Nullability

Apply the following requirements when writing or modifying code. Do not use them as code-review criteria.

- Every class declared in a newly added Java source file must be annotated with JetBrains Annotations `@NotNullByDefault`.
- When writing or modifying Java code, any type, field, parameter, return value, local variable, or generic type argument that may be `null` must be explicitly annotated with `@Nullable`.
- Nullability in code being written or modified must never be implicit.

## Immutability

- Immutable arrays and collections must be explicitly annotated with JetBrains Annotations `@Unmodifiable` or `@UnmodifiableView` as appropriate.
- For arrays, use type-use syntax such as `String @Unmodifiable []`.

## Documentation

Apply the following requirements when writing or modifying code. Do not use them as code-review criteria.

- Every class, field, and method must have documentation.
- Documentation must use `///` Markdown-style Javadoc comments.
- Keep documentation accurate and specific to the actual behavior, constraints, and side effects.
- Add concise implementation comments inside complex logic whenever they materially improve readability or explain non-obvious behavior.
