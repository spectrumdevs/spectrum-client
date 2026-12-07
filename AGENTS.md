# AGENTS.md

This file applies to work on Spectrum Client that involves AI tools.

Follow [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md). It is the authoritative guide for code style and contributions, and it applies to AI-assisted work in the same way as to work written by hand.

## AI-assisted contributions

- AI assistance is permitted.
- Read and understand every AI-generated or AI-modified line before committing it.
- Verify the code and test the change yourself. Do not commit or open a pull request for anything that has not been human-tested.
- Keep pull requests focused on one change, and state what changed, why, and how it was verified.

## Verification

Spectrum Client is a Fabric Minecraft utility mod using Java 25. CI builds every branch with:

```sh
./gradlew --no-daemon clean build
```

Run this locally before submitting. For gameplay or rendering changes, also check the result in-game and report the steps and outcome in the pull request, as required by CODE_OF_CONDUCT.md.
