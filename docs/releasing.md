# Releasing Pembana™ Tools

Use [Maven publication](https://github.com/pembana/pembana-tools/actions/workflows/release.yml)
on `main` to publish the `org.pembana.tools` parent POM and all libraries together.
The [workflow](../.github/workflows/release.yml) runs only on manual dispatch.
It serializes publications and defaults to a dry run.

## Configure GitHub and Central

1. Use a publishing account with access to the verified `org.pembana`
   namespace in the [Central Portal](https://central.sonatype.com/publishing/namespaces).
   Generate a [Portal user token](https://central.sonatype.org/publish/generate-portal-token/).
   To publish development builds, also [enable snapshots](https://central.sonatype.org/publish/publish-portal-snapshots/)
   for the namespace.
2. Open **Settings → Secrets and variables → Actions** in Pembana Tools.
3. Add the five **repository secrets** below. A dry run needs the three
   GPG values and uses placeholder Portal credentials.
4. Publish the public key to a [Central-supported keyserver](https://central.sonatype.org/publish/requirements/gpg/).
   The workflow signs Git commits, tags and Maven artifacts with the same key.
   Give the key a primary user ID of `Name <email>` and register the public key
   with the GitHub account that has verified that email. Refresh both exports
   when renewing the key.
5. Check that repository rules allow the built-in `GITHUB_TOKEN` to fast-forward
   `main`, create `v*` tags and publish GitHub releases. Only the push and GitHub
   release jobs request `contents: write`. The checks run in this workflow
   before the push. No personal access token is required.

| Repository secret | Value |
| --- | --- |
| `JRELEASER_GPG_PUBLIC_KEY` | ASCII-armored public key |
| `JRELEASER_GPG_SECRET_KEY` | Matching ASCII-armored private key, one primary key |
| `JRELEASER_GPG_PASSPHRASE` | Private key passphrase |
| `JRELEASER_NEXUS2_USERNAME` | Central Portal token username |
| `JRELEASER_NEXUS2_PASSWORD` | Central Portal token password |

The last two secrets supply the same Portal token to the Central release and
snapshot deployers. Keep private keys, tokens and local settings outside the
checkout.

The caller passes only the named repository secrets. Dry runs withhold the
Portal token. The build matrix receives no release secrets. Restrict write
access and review workflow changes because other workflows in the repository
can also use [repository secrets](https://docs.github.com/en/actions/reference/security/secure-use).

## Run a publication

For a release, curate the single `## Unreleased` section in
[CHANGELOG.md](../CHANGELOG.md) on `main`. Start with a short overview, then
group changes under `###` headings as in
[Pembana Search M2](https://github.com/pembana/pembana-search/releases/tag/v1.0.0-M2).
Include at least one change. Use only relevant sections, link changes to
commits or documentation and credit contributors.

The shared action promotes `###` headings to `##` in the GitHub release notes.
Use repository-relative paths such as `pembana-font-tools/README.md#export-a-face`
for guides so the links point to the release tag. Use absolute URLs for commits
and profiles. The action appends **Full changelog** automatically, linking to
the tagged changelog for the first release and a tag comparison thereafter.
Review the rendered notes in the **Prepare publication** job summary during
the dry run.

Open **Actions → Maven publication → Run workflow**, select **main** and
leave **dry-run** checked. For a project currently at `1.0.0-SNAPSHOT`, use
one of the following combinations.

| Mode | Release version | Next snapshot version | Result when live |
| --- | --- | --- | --- |
| `release` | `1.0.0-M1` | Leave empty | Milestone and GitHub prerelease |
| `release` | `1.0.0-RC1` | Leave empty | Release candidate and GitHub prerelease |
| `release` | `1.0.0` | `1.0.1-SNAPSHOT` | Stable release |
| `snapshot` | Leave empty | Leave empty | Timestamped development build only |

In release mode, enter a release version matching the current snapshot
base. For milestones and RCs, leave **next-snapshot-version** blank to keep
the snapshot from the root POM (`1.0.0-SNAPSHOT` in these examples), or
enter a later snapshot. Stable releases require a later snapshot. The
workflow resolves the value during preparation and shows it in the run
summary. In snapshot mode, leave both fields blank. The workflow uses the
committed snapshot and leaves Git refs and the changelog alone.

Review the source revision, CI results, release notes and the `signed-*`
artifact. A dry run signs locally on the runner and stores workflow artifacts.
It does not upload to Central, push Git refs or create a GitHub release.
It cannot confirm Portal permissions or server-side validation.

To publish, **start a new run** on the same reviewed tip with the same inputs
and **dry-run unchecked**. Repeat the dry run if `main` changed. The live run
prepares its own signed commits and reruns verification. Released versions
on [Maven Central are immutable](https://central.sonatype.org/publish/requirements/immutability/).

## What the workflow checks

1. For a release, prepare a signed release commit, a signed `v<version>` tag
   and a signed next-snapshot commit. Save the refs in a Git bundle. The
   release commit contains the versioned changelog. The next commit restores
   an empty `## Unreleased` section.
2. Run [Maven CI](../.github/workflows/maven.yml) on the prepared release
   commit or the selected snapshot commit with Java 21 and 25. Both builds
   check tests, coverage, notices, runtime dependencies, the packaged CLI and
   Brotli compatibility. The FileUpload consumer tests run the packaged
   JAR with plain Spring MVC and Spring Boot. The Java 21 build stages its
   tested files locally.
3. The [Maven release action](https://github.com/pembana/maven-release-action) runs
   JReleaser to check the POMs, sign the staged files and create checksums.
   Its Java verifier checks the file list, compares all three POMs against
   the checkout and verifies all nine signatures and the MD5, SHA-1,
   SHA-256 and SHA-512 checksums. It compares the release ZIP with the
   staged files. Expect the `pembana-tools` POM and four artifacts for each
   library, `pembana-font-tools` and `pembana-fileupload-spring-mvc`. Each library
   contributes a POM, binary JAR, sources JAR and Javadoc JAR. Update the
   [artifact list](../.github/release/artifacts.properties) when adding a
   module or classifier.
4. A live snapshot goes to the
   [Central snapshot repository](https://central.sonatype.com/repository/maven-snapshots/)
   through JReleaser's `nexus2.snapshot-deploy`. This finishes the run.
5. For live releases, JReleaser's [UPLOAD stage](https://jreleaser.org/guide/latest/reference/deploy/maven/maven-central.html#_staged_deployments)
   submits the signed repository to Central. After `VALIDATED`, the workflow
   atomically pushes the tag and both commits, provided `main` still points to
   the dispatch commit. JReleaser then uses `PUBLISH` with the recorded
   deployment ID. The GitHub release follows confirmation of `PUBLISHED`.

Run artifacts are retained for 30 days. The `signed-*` archive contains the
revision, SHA-256 manifest, signed repository and, for releases, Central ZIP.
The `prepared-release-*` archive contains the Git bundle and rendered notes.
The optional Maven `security` profile runs separately from these checks.

## Updating the shared action

The [publication workflow](../.github/workflows/release.yml) calls the
shared preparation and publication workflows. [Maven CI](../.github/workflows/maven.yml)
restores the release bundle through the shared checkout action. Pin all
three references to the same reviewed commit of the
[Maven release action](https://github.com/pembana/maven-release-action). Run both a snapshot and
a release dry run after changing the pin.

The [artifact list](../.github/release/artifacts.properties) declares the
group ID, root artifact ID and expected JAR suffixes. Update it when adding
a module or classifier. The root POM is included automatically.

## Local dry run

Use JDK 21 at the repository root with `gpg` and `gpgv`. The JDK runs the
verifier directly from source. It has no dependencies on the library modules.
Normal Maven builds skip deployment. The explicit `publication` profile
makes Maven's `deploy` phase stage the reactor in `target/staging-deploy`.
This also installs the artifacts in the local Maven repository.

```sh
./mvnw -B -ntp -Djava.awt.headless=true -Ppublication clean deploy
```

Check out the [Maven release action](https://github.com/pembana/maven-release-action)
alongside this repository at the commit pinned in the workflows.
For signing, set the three GPG variables from the table in your environment.
Use a disposable key for local tests. The following subshell uses placeholder
tokens and forces JReleaser's dry run. It may perform read-only lookups for
the public signing key. The current POM version selects the deployer.

```sh
(
  set -eu
  export JRELEASER_GITHUB_TOKEN=dry-run
  export JRELEASER_MAVENCENTRAL_STAGE=UPLOAD
  export JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME=dry-run
  export JRELEASER_MAVENCENTRAL_SONATYPE_PASSWORD=dry-run
  export JRELEASER_NEXUS2_USERNAME=dry-run
  export JRELEASER_NEXUS2_PASSWORD=dry-run
  ./mvnw -B -ntp -N -Ppublication -Djreleaser.dry.run=true jreleaser:deploy
  version=$(./mvnw -B -ntp -q -N help:evaluate -Dexpression=project.version -DforceStdout -Dstyle.color=never)
  java ../maven-release-action/src/main/java/com/pembana/release/VerifyPublication.java \
    "$version" .github/release/artifacts.properties
)
```

To exercise the release deployer locally, use a disposable clone. Before
staging, set a release version with
`./mvnw -B -ntp -Pversions versions:set -DnewVersion=1.0.0-M1 -DgenerateBackupPoms=false`.
Run the full workflow dry run on GitHub to check the Git preparation and
compatibility jobs together.

## Recovery

- **Validation fails or upload times out.** Check the run logs and
  [Central deployments](https://central.sonatype.com/publishing/deployments)
  for an existing upload before retrying. Record its ID. Resolve validation
  errors and discard any abandoned unpublished deployment.
- **Main advanced or a tag conflicts.** The atomic push leaves both remote
  refs unchanged. Inspect the conflict, discard the unused deployment and
  start a fresh dry run from the reviewed tip.
- **A later job fails.** Use **Re-run failed jobs** on the original run.
  The push recognizes its own existing tag and commits. The publication job
  waits for an in-progress publication and accepts an already published ID.
  Keep the signed tag and the original bundle. If needed, inspect the same
  deployment ID in Central before taking any manual action.
- **GitHub release creation fails.** Retry the failed job. It checks any
  existing release against the expected title, prerelease flag and notes.
  Do not republish the Maven version.
