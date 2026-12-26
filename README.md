# Substack for Android

This applet uses Java Views and a TypeScript page adapter. It requires a Moksha Java SDK whose session builder supports named browser profiles. Check the installed API before building.

```sh
moksha applet kit api --target java --json
moksha applet prepare .
moksha applet check .
moksha applet build .
```

Use the default Dev APK. Open the website to sign in. Close the site to return to the reader. Each of the two account slots has its own browser profile. A slot number is a local label. It does not identify the signed-in person. Reading preferences apply to both slots.

The [website guide](docs/site.md) separates observed controls from unverified actions. The [plan](docs/plan.md) describes the remaining work. Native feed, search and article rendering require an authenticated session. The current adapter bounds each snapshot. Use the website for oversized articles, media, interactions, conversations, settings and publishing.
