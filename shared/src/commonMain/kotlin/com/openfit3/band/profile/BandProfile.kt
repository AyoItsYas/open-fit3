package com.openfit3.band.profile

import com.openfit3.band.BandSetting
import com.openfit3.database.BandProfile
import com.openfit3.database.BandProfileApplyResult
import com.openfit3.database.BandProfileNotificationSettings
import com.openfit3.database.BandProfileSummary

expect fun ensureDefaultBandProfile(
    seedSettings: Map<BandSetting, Boolean>? = null,
): BandProfile?
expect fun listBandProfiles(): List<BandProfileSummary>
expect fun getBandProfile(profileId: String): BandProfile?
expect fun createBandProfile(
    name: String,
    description: String? = null,
    settings: Map<BandSetting, Boolean>? = null,
    notificationSettings: BandProfileNotificationSettings? = null,
): BandProfile?
expect fun captureCurrentBandProfile(
    name: String,
    description: String? = null,
): BandProfile?
expect fun updateBandProfileSettings(
    profileId: String,
    settings: Map<BandSetting, Boolean>,
    notificationSettings: BandProfileNotificationSettings? = null,
): BandProfile?
expect fun renameBandProfile(profileId: String, newName: String): BandProfile?
expect fun deleteBandProfile(profileId: String): Boolean
expect fun applyBandProfile(profileId: String): BandProfileApplyResult
expect fun getActiveBandProfileId(): String?
