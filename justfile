# what CI runs
check:
    ./gradlew assembleDebug lintDebug testDebugUnitTest assembleNightly :baselineprofile:assemble

fix:
    ./gradlew lintFix

sort-supported-extension:
    #!/usr/bin/env bash
    for f in app/src/main/resources/supported_extensions/*; do
        sort "$f" -o "$f"
    done
