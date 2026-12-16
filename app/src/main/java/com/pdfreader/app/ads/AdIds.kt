package com.pdfreader.app.ads

/**
 * DEC-004 (`docs/DECISIONS_AND_OPEN_QUESTIONS.md`): AdMob ad unit ids. The real AdMob
 * account/app ("PDF Reader", Android) was created 2026-11-05, replacing Google's published
 * test banner unit used until then. The App ID in `AndroidManifest.xml`'s
 * `com.google.android.gms.ads.APPLICATION_ID` meta-data was swapped at the same time.
 *
 * Swapped again 2026-12-16 to the ad unit under the AdMob app entry linked to the Google
 * Play listing, after discovering AdMob had created a second, unlinked app entry that could
 * not be merged with the original.
 */
internal const val BANNER_AD_UNIT_ID = "ca-app-pub-2042589318187226/8752059619"
