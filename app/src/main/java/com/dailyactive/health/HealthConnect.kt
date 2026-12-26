package com.dailyactive.health

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import kotlin.coroutines.cancellation.CancellationException

enum class HcAvailability {
    Available,

    /** Health Connect is installed but too old for this client. */
    NeedsUpdate,

    /** Android 9–13 without the Health Connect app. */
    NotInstalled,

    /** Android 8: Health Connect doesn't run here. */
    Unsupported,
}

/** One permission Stryde asks for, with how the connect screen describes it. */
data class HcPermission(val id: String, val label: String, val write: Boolean = false, val required: Boolean = false)

object HealthConnect {
    const val PROVIDER = "com.google.android.apps.healthdata"
    private const val TAG = "StrydeHealth"

    // Not in connect-client 1.1.0 yet; Android 15 grants every app's routes with it.
    private const val READ_EXERCISE_ROUTES = "android.permission.health.READ_EXERCISE_ROUTES"

    val READ_EXERCISE = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val READ_DISTANCE = HealthPermission.getReadPermission(DistanceRecord::class)
    val READ_CALORIES = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
    val READ_ELEVATION = HealthPermission.getReadPermission(ElevationGainedRecord::class)
    val READ_HEART_RATE = HealthPermission.getReadPermission(HeartRateRecord::class)
    val READ_RESTING_HR = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
    val READ_STEPS = HealthPermission.getReadPermission(StepsRecord::class)
    val WRITE_EXERCISE = HealthPermission.getWritePermission(ExerciseSessionRecord::class)
    val WRITE_DISTANCE = HealthPermission.getWritePermission(DistanceRecord::class)
    val WRITE_CALORIES = HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class)
    const val READ_BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    const val READ_HISTORY = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

    fun availability(context: Context): HcAvailability {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return HcAvailability.Unsupported
        return when (safe(HealthConnectClient.SDK_UNAVAILABLE) { HealthConnectClient.getSdkStatus(context, PROVIDER) }) {
            HealthConnectClient.SDK_AVAILABLE -> HcAvailability.Available
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HcAvailability.NeedsUpdate
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) HcAvailability.Unsupported else HcAvailability.NotInstalled
        }
    }

    /** The client, or null when Health Connect isn't usable on this phone right now. */
    fun client(context: Context): HealthConnectClient? {
        if (availability(context) != HcAvailability.Available) return null
        return safe(null) { HealthConnectClient.getOrCreate(context, PROVIDER) }
    }

    private fun feature(client: HealthConnectClient, feature: Int): Boolean =
        safe(false) { client.features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE }

    /** Everything Stryde may ask for on this phone, in the order the connect screen lists it. */
    fun permissions(context: Context): List<HcPermission> {
        val client = client(context)
        return buildList {
            add(HcPermission(READ_EXERCISE, appString(R.string.health_workouts), required = true))
            add(HcPermission(READ_DISTANCE, appString(R.string.home_distance)))
            add(HcPermission(READ_CALORIES, appString(R.string.health_active_calories)))
            add(HcPermission(READ_ELEVATION, appString(R.string.health_elevation_gained)))
            add(HcPermission(READ_HEART_RATE, appString(R.string.health_heart_rate)))
            add(HcPermission(READ_RESTING_HR, appString(R.string.health_resting_heart_rate)))
            add(HcPermission(READ_STEPS, appString(R.string.health_steps)))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) add(HcPermission(READ_EXERCISE_ROUTES, appString(R.string.health_workout_routes)))
            if (client != null && feature(client, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)) {
                add(HcPermission(READ_BACKGROUND, appString(R.string.health_sync_in_the_background)))
            }
            if (client != null && feature(client, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)) {
                add(HcPermission(READ_HISTORY, appString(R.string.health_older_workouts)))
            }
            add(HcPermission(WRITE_EXERCISE, appString(R.string.health_workouts), write = true))
            add(HcPermission(WRITE_DISTANCE, appString(R.string.home_distance), write = true))
            add(HcPermission(WRITE_CALORIES, appString(R.string.health_active_calories), write = true))
        }
    }

    suspend fun granted(context: Context): Set<String> {
        val client = client(context) ?: return emptySet()
        return try {
            client.permissionController.getGrantedPermissions()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't read granted permissions", e)
            emptySet()
        }
    }

    /** Play Store page for Health Connect (install or update). */
    fun playStoreIntent(): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PROVIDER&url=healthconnect%3A%2F%2Fonboarding"))
            .setPackage("com.android.vending")

    private fun playStoreWebIntent(): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PROVIDER"))

    fun openPlayStore(context: Context) {
        if (!start(context, playStoreIntent())) start(context, playStoreWebIntent())
    }

    /** Health Connect's own screen, where the user can manage Stryde's access and data. */
    fun openSettings(context: Context) {
        val manage = safe(null) { HealthConnectClient.getHealthConnectManageDataIntent(context, PROVIDER) }
        if (manage != null && start(context, manage)) return
        start(context, Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Health Connect calls can throw anything from RemoteException to IllegalState on odd devices. */
    private inline fun <T> safe(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Health Connect call failed", e)
        fallback
    }
}

/** Health Connect exercise types ↔ the stable keys domain/HealthMapping.kt uses. */
object ExerciseKeys {
    private val byInt: Map<Int, String> = mapOf(
        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT to "other_workout",
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON to "badminton",
        ExerciseSessionRecord.EXERCISE_TYPE_BASEBALL to "baseball",
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL to "basketball",
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING to "biking",
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY to "biking_stationary",
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP to "boot_camp",
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING to "boxing",
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS to "calisthenics",
        ExerciseSessionRecord.EXERCISE_TYPE_CRICKET to "cricket",
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING to "dancing",
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL to "elliptical",
        ExerciseSessionRecord.EXERCISE_TYPE_EXERCISE_CLASS to "exercise_class",
        ExerciseSessionRecord.EXERCISE_TYPE_FENCING to "fencing",
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN to "football_american",
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AUSTRALIAN to "football_australian",
        ExerciseSessionRecord.EXERCISE_TYPE_FRISBEE_DISC to "frisbee_disc",
        ExerciseSessionRecord.EXERCISE_TYPE_GOLF to "golf",
        ExerciseSessionRecord.EXERCISE_TYPE_GUIDED_BREATHING to "guided_breathing",
        ExerciseSessionRecord.EXERCISE_TYPE_GYMNASTICS to "gymnastics",
        ExerciseSessionRecord.EXERCISE_TYPE_HANDBALL to "handball",
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to "high_intensity_interval_training",
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING to "hiking",
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_HOCKEY to "ice_hockey",
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING to "ice_skating",
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS to "martial_arts",
        ExerciseSessionRecord.EXERCISE_TYPE_PADDLING to "paddling",
        ExerciseSessionRecord.EXERCISE_TYPE_PARAGLIDING to "paragliding",
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES to "pilates",
        ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL to "racquetball",
        ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING to "rock_climbing",
        ExerciseSessionRecord.EXERCISE_TYPE_ROLLER_HOCKEY to "roller_hockey",
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING to "rowing",
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE to "rowing_machine",
        ExerciseSessionRecord.EXERCISE_TYPE_RUGBY to "rugby",
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING to "running",
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL to "running_treadmill",
        ExerciseSessionRecord.EXERCISE_TYPE_SAILING to "sailing",
        ExerciseSessionRecord.EXERCISE_TYPE_SCUBA_DIVING to "scuba_diving",
        ExerciseSessionRecord.EXERCISE_TYPE_SKATING to "skating",
        ExerciseSessionRecord.EXERCISE_TYPE_SKIING to "skiing",
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING to "snowboarding",
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING to "snowshoeing",
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER to "soccer",
        ExerciseSessionRecord.EXERCISE_TYPE_SOFTBALL to "softball",
        ExerciseSessionRecord.EXERCISE_TYPE_SQUASH to "squash",
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING to "stair_climbing",
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE to "stair_climbing_machine",
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING to "strength_training",
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING to "stretching",
        ExerciseSessionRecord.EXERCISE_TYPE_SURFING to "surfing",
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER to "swimming_open_water",
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL to "swimming_pool",
        ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS to "table_tennis",
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS to "tennis",
        ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL to "volleyball",
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING to "walking",
        ExerciseSessionRecord.EXERCISE_TYPE_WATER_POLO to "water_polo",
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING to "weightlifting",
        ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR to "wheelchair",
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA to "yoga",
    )
    private val byKey = byInt.entries.associate { (k, v) -> v to k }

    fun key(type: Int): String = byInt[type] ?: "other_workout"
    fun type(key: String): Int = byKey[key] ?: ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
}
