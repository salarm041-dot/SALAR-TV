// Trigger a fresh validation run for the corrected HLS audit workflow.
package com.salar.tv

import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder
import android.app.Activity
import java.io.File
import android.os.Bundle
import android.content.res.Configuration
import android.os.Build
import android.app.PictureInPictureParams
import android.util.Rational
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject

private var Gold by mutableStateOf(Color(0xFFD6AD62))
private var Background by mutableStateOf(Color(0xFF0B0D13))
private var Panel by mutableStateOf(Color(0xFF171B26))
private var TextMain by mutableStateOf(Color(0xFFF5F1E8))
private var SecondaryText by mutableStateOf(Color.LightGray)
private var MutedText by mutableStateOf(Color.Gray)

private const val REMOTE_TV_PLAYLIST = "https://raw.githubusercontent.com/salarm041-dot/SALAR-TV/feature/dual-server-stage09/patch/channels.m3u"
private const val REMOTE_RADIO_PLAYLIST = "https://raw.githubusercontent.com/salarm041-dot/SALAR-TV/feature/dual-server-stage09/patch/radio-candidates.m3u"
private const val REMOTE_TELEWEBION_AUTH_PLAYLIST = "https://raw.githubusercontent.com/kgkaku/IRIB-Live-Channels-Playlist/main/irib-extvlcopt.m3u"
// Per-channel Telewebion auth headers are refreshed from the public VLC-compatible playlist.

private fun navigationLabel(persian: String, language: String): String {
    val labels = mapOf(
        "خانه" to mapOf("en" to "Home", "ar" to "الرئيسية", "tr" to "Ana sayfa", "ku" to "ماڵەوە"),
        "تلویزیون" to mapOf("en" to "TV", "ar" to "التلفزيون", "tr" to "Televizyon", "ku" to "تەلەفزیۆن"),
        "رادیو" to mapOf("en" to "Radio", "ar" to "الراديو", "tr" to "Radyo", "ku" to "ڕادیۆ"),
        "علاقه‌مندی‌ها" to mapOf("en" to "Favorites", "ar" to "المفضلة", "tr" to "Favoriler", "ku" to "دڵخوازەکان"),
        "بیشتر" to mapOf("en" to "More", "ar" to "المزيد", "tr" to "Daha fazla", "ku" to "زیاتر")
    )
    return labels[persian]?.get(language) ?: persian
}

data class Channel(
    val name: String,
    val url: String,
    val country: String = "سایر",
    val kind: String = "تلویزیون",
    val favorite: Boolean = false,
    val logoUrl: String = "",
    val groupTitle: String = "",
    val vpnRequired: Boolean = false,
    val httpHeaders: Map<String, String> = emptyMap(),
    val backupUrl: String = "",
    val preferredSource: Int = 0
)

data class SubtitleChoice(val groupIndex: Int, val trackIndex: Int, val label: String)
data class VideoQualityChoice(val groupIndex: Int, val trackIndex: Int, val label: String)

data class ScheduledRecording(val name: String, val url: String, val startMillis: Long, val durationMinutes: Int) {
    val requestCode: Int get() = (name + url + startMillis).hashCode()
}

class MainActivity : ComponentActivity() {
    var pipMode by mutableStateOf(false)
        private set
    var activePlayer: ExoPlayer? = null

    fun enterPlayerPictureInPicture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (activePlayer?.isPlaying != true) {
            android.widget.Toast.makeText(this, "ابتدا پخش زنده را اجرا کنید.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }.onFailure {
            android.widget.Toast.makeText(this, "ورود به تصویر در تصویر ممکن نشد.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activePlayer?.isPlaying == true) {
            enterPlayerPictureInPicture()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode = isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pipMode = isInPictureInPictureMode
        setContent {
            SalarTvLaunch(isInPip = pipMode) {
                SalarTvApp(isInPip = pipMode)
            }
        }
    }
}

@Composable
private fun SalarTvLaunch(isInPip: Boolean, content: @Composable () -> Unit) {
    var showSplash by remember { mutableStateOf(!isInPip) }
    LaunchedEffect(isInPip) {
        if (isInPip) {
            showSplash = false
        } else {
            showSplash = true
            delay(2300)
            showSplash = false
        }
    }
    if (showSplash) {
        val splashMotion = rememberInfiniteTransition(label = "salarSplash")
        val pulse = splashMotion.animateFloat(
            initialValue = 0.86f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 780),
                repeatMode = RepeatMode.Reverse
            ),
            label = "logoPulse"
        )
        val tilt = splashMotion.animateFloat(
            initialValue = -5f,
            targetValue = 5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500),
                repeatMode = RepeatMode.Reverse
            ),
            label = "logoTilt"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF050505)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_salar_tv),
                    contentDescription = "لوگوی کامل SALAR TV",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(148.dp)
                        .padding(9.dp)
                        .graphicsLayer {
                            scaleX = pulse.value
                            scaleY = pulse.value
                            rotationZ = tilt.value
                        }
                )
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = "SALAR TV",
                    color = Color(0xFFE2B85F),
                    fontSize = 29.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "سید سالار موسوی ملکی",
                    color = Color(0xFFF5F1E8),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "نسخه ۱٫۰",
                    color = Color(0xFFB9A477),
                    fontSize = 12.sp
                )
            }
        }
    } else {
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalarTvApp(isInPip: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("salar_tv", 0) }
    var appFontScale by remember { mutableFloatStateOf(prefs.getFloat("font_scale", 1f).coerceIn(0.85f, 1.3f)) }
    var weakInternetMode by remember { mutableStateOf(prefs.getBoolean("weak_internet_mode", false)) }
    val channels = remember {
        mutableStateListOf<Channel>().apply {
            val raw = prefs.getString("channels", "[]") ?: "[]"
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(Channel(o.optString("name"), o.optString("url"), o.optString("country"),
                        o.optString("kind"), o.optBoolean("favorite"), o.optString("logoUrl"), o.optString("groupTitle"),
                        o.optBoolean("vpnRequired", false),
                        buildMap {
                            val storedHeaders = o.optJSONObject("httpHeaders") ?: JSONObject()
                            val keys = storedHeaders.keys()
                            while (keys.hasNext()) { val key = keys.next(); put(key, storedHeaders.optString(key)) }
                        },
                        o.optString("backupUrl"),
                        o.optInt("preferredSource", 0).coerceIn(0, 1)))
                }
            }
        }
    }
    fun saveChannels() {
        val arr = JSONArray()
        channels.forEach { c ->
            arr.put(JSONObject().put("name", c.name).put("url", c.url)
                .put("country", c.country).put("kind", c.kind).put("favorite", c.favorite)
                .put("logoUrl", c.logoUrl).put("groupTitle", c.groupTitle)
                .put("vpnRequired", c.vpnRequired).put("httpHeaders", JSONObject(c.httpHeaders))
                .put("backupUrl", c.backupUrl).put("preferredSource", c.preferredSource))
        }
        prefs.edit().putString("channels", arr.toString()).apply()
    }

    // Enable Persian subtitle translation once for existing installs as well as new installs.
    LaunchedEffect(Unit) {
        if (!prefs.getBoolean("persian_subtitle_default_migrated", false)) {
            prefs.edit()
                .putBoolean("live_subtitle_enabled", true)
                .putBoolean("persian_subtitle_default_migrated", true)
                .apply()
        }
    }

    // Seed the bundled public playlist once. Existing user channels are preserved.
    LaunchedEffect(Unit) {
        val bundled = runCatching {
            context.assets.open("channels.m3u").bufferedReader().use { parseM3u(it.readText()) }
        }.getOrDefault(emptyList())
        // Replace obsolete built-in pilgrimage links without touching user-added locations.
        val obsoletePilgrimageUrls = setOf(
            "https://haram.razavi.ir/live",
            "https://imamhussain.gov.iq/english/live",
            "https://en.imamali.net/live/",
            "https://imamhusseintv.com/en/live/6",
            "https://www.youtube.com/embed/kYqGbBqmp8g?autoplay=1&playsinline=1",
            "https://www.youtube.com/embed/9A1S0xAPVIs?autoplay=1&playsinline=1"
        )
        channels.removeAll { it.country == "زیارت آنلاین" && it.url in obsoletePilgrimageUrls }
        val pilgrimage = listOf(
            Channel("حرم مطهر رضوی — پخش زنده رسمی", "https://haram.razavi.ir/live", "زیارت آنلاین", "وب", groupTitle = "مشهد مقدس"),
            Channel("حرم امام حسین (ع) — پخش زنده ۲۴ ساعته رسمی", "https://www.youtube.com/@imamhussainlivestream/live", "زیارت آنلاین", "وب", groupTitle = "کربلا"),
            Channel("حرم امام حسین (ع) — پخش زنده وبگاه رسمی", "https://imamhussain.gov.iq/persian/live", "زیارت آنلاین", "وب", groupTitle = "کربلا"),
            Channel("حرم مطهر امام علی (ع) — پخش زنده رسمی", "https://en.imamali.net/live/", "زیارت آنلاین", "وب", groupTitle = "نجف اشرف"),
            Channel("مسجدالحرام مکه — پخش زنده قرآن TV", "https://www.youtube.com/embed/live_stream?channel=UCos52azQNBgW63_9uDJoPDA&autoplay=1&playsinline=1", "زیارت آنلاین", "وب", groupTitle = "مکه مکرمه"),
            Channel("مسجدالنبی مدینه — پخش زنده ۲۴ ساعته شبکه السنة النبوية", "https://www.youtube.com/@SaudiSunnahTv/live", "زیارت آنلاین", "وب", groupTitle = "مدینه منوره")
        )
        val arabic = runCatching {
            context.assets.open("arabic-channels.m3u").bufferedReader().use { parseM3u(it.readText()) }
        }.getOrDefault(emptyList())
        val world = runCatching {
            context.assets.open("world-channels.m3u").bufferedReader().use { parseM3u(it.readText()) }
        }.getOrDefault(emptyList())
        // Seed the radio directory on every app launch as well. Earlier builds
        // shipped radio-candidates.m3u only as a remote refresh source, so the
        // national and provincial stations never appeared on a fresh install.
        val bundledRadio = runCatching {
            context.assets.open("radio-candidates.m3u").bufferedReader().use { parseM3u(it.readText()) }
        }.getOrDefault(emptyList()).filter { it.kind == "رادیو" }

        // Migrate built-in radio entries to the freshly validated bundle on
        // existing installs. Preserve user-added stations, favorites and the
        // user's drag-and-drop order, but remove dead/out-of-scope built-ins.
        val bundledRadioGroups = listOf(
            "ایران / شبکه‌های سراسری رادیو",
            "ایران / شبکه‌های استانی رادیو",
            "رادیو فارسی خارج از ایران",
            "رادیو فارسی ایران",
            "فارسی‌زبان خارج از ایران"
        )
        fun isBundledRadio(channel: Channel): Boolean =
            channel.kind == "رادیو" && bundledRadioGroups.any { channel.groupTitle.contains(it) }
        fun radioIdentity(name: String): String =
            name.replace(Regex("""\s*[\(（](?:تبریز|گیلان|مشهد|ارومیه|اردبیل|کرمانشاه)[\)）]"""), "")
                .lowercase(Locale.ROOT).replace("ي", "ی").replace("ك", "ک")
                .replace(Regex("""[^\p{L}\p{N}]"""), "")
        val bundledRadioByIdentity = bundledRadio.associateBy { radioIdentity(it.name) }
        if (!prefs.getBoolean("radio_stream_migration_v1", false)) {
            // Correct URLs/names for existing built-in stations without disturbing
            // their list positions or favorites. Collapse duplicate built-in
            // station names while retaining a favorite flag from any duplicate.
            val firstRadioIndex = mutableMapOf<String, Int>()
            val duplicateRadioIndexes = mutableListOf<Int>()
            channels.indices.forEach { index ->
                val old = channels[index]
                if (isBundledRadio(old)) {
                    val key = radioIdentity(old.name)
                    val firstIndex = firstRadioIndex[key]
                    if (firstIndex == null) {
                        firstRadioIndex[key] = index
                        val fresh = bundledRadioByIdentity[key]
                        if (fresh != null && old.url != fresh.url) {
                            channels[index] = fresh.copy(favorite = old.favorite)
                        }
                    } else {
                        val first = channels[firstIndex]
                        if (old.favorite && !first.favorite) {
                            channels[firstIndex] = first.copy(favorite = true)
                        }
                        duplicateRadioIndexes.add(index)
                    }
                }
            }
            duplicateRadioIndexes.asReversed().forEach { channels.removeAt(it) }
            // Remove only explicitly obsolete/out-of-scope entries from earlier
            // bundled releases; user-created stations and custom groups stay intact.
            val obsoleteRadioNames = listOf(
                "رادیو مهر", "رادیو البلاد", "امبدد", "رادیو فرانسه فارسی",
                "رادیو صدای آمریکا", "رادیو عربی", "رادیو انگلیسی", "رادیو دری",
                "رادیو باران (گیلان)", "رادیو جوان (جریان جایگزین HTTPS)"
            )
            channels.removeAll { channel ->
                channel.kind == "رادیو" && obsoleteRadioNames.any { channel.name.contains(it) }
            }
            prefs.edit().putBoolean("radio_stream_migration_v1", true).apply()
        }

        val existing = channels.map { it.url.trim().lowercase(Locale.ROOT) }.toMutableSet()
        val freshBuiltIns = (bundled + pilgrimage + arabic + world + bundledRadio)
            .distinctBy { it.url.trim().lowercase(Locale.ROOT) }
            .filter { it.url.isNotBlank() && existing.add(it.url.trim().lowercase(Locale.ROOT)) }
        channels.addAll(freshBuiltIns)
        saveChannels()
        prefs.edit().putBoolean("built_in_seeded", true).apply()
    }

    val selectedDynamicCountries = remember {
        mutableStateListOf<String>().apply {
            val ordered = runCatching {
                val json = JSONArray(prefs.getString("home_dynamic_countries_order", "[]") ?: "[]")
                List(json.length()) { json.optString(it) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList())
            val legacy = prefs.getStringSet("home_dynamic_countries", emptySet())?.toList().orEmpty()
            addAll((ordered + legacy).distinct())
        }
    }
    fun rememberDynamicCountry(country: String) {
        if (country !in selectedDynamicCountries) {
            selectedDynamicCountries.add(country)
            prefs.edit()
                .putString("home_dynamic_countries_order", JSONArray(selectedDynamicCountries).toString())
                .putStringSet("home_dynamic_countries", selectedDynamicCountries.toSet())
                .apply()
        }
    }
    var page by remember { mutableStateOf("خانه") }
    var pageBeforePlayer by remember { mutableStateOf("خانه") }
    val pageHistory = remember { mutableStateListOf<String>() }
    var lastObservedPage by remember { mutableStateOf("خانه") }
    var handlingBackNavigation by remember { mutableStateOf(false) }
    var iranTvSection by remember { mutableStateOf("همه") }
    LaunchedEffect(page) {
        if (lastObservedPage != page) {
            if (handlingBackNavigation) handlingBackNavigation = false
            else pageHistory.add(lastObservedPage)
            lastObservedPage = page
        }
    }
    var isRefreshingChannels by remember { mutableStateOf(false) }
    var lastChannelRefresh by remember { mutableStateOf(prefs.getString("last_channel_refresh", "") ?: "") }
    val refreshScope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Channel?>(null) }
    var backgroundRadioEnabled by remember { mutableStateOf(prefs.getBoolean("background_radio_enabled", false)) }
    var backgroundRadioActive by remember { mutableStateOf(false) }
    val selectedPlaybackUrl = selected?.let { channel ->
        if (channel.preferredSource == 1 && channel.backupUrl.isNotBlank()) channel.backupUrl else channel.url
    }
    val lockedChannelUrls = remember {
        mutableStateListOf<String>().apply {
            runCatching {
                val saved = JSONArray(prefs.getString("child_locked_urls", "[]") ?: "[]")
                for (i in 0 until saved.length()) add(saved.optString(i))
            }
        }
    }
    var childPinHash by remember { mutableStateOf(prefs.getString("child_lock_pin_hash", "") ?: "") }
    var pendingLockedChannel by remember { mutableStateOf<Channel?>(null) }
    var showChildPinDialog by remember { mutableStateOf(false) }
    var childPinEntry by remember { mutableStateOf("") }
    var childPinError by remember { mutableStateOf("") }
    fun saveLockedChannels() {
        prefs.edit().putString("child_locked_urls", JSONArray(lockedChannelUrls).toString()).apply()
    }
    fun selectChannel(channel: Channel) {
        pageBeforePlayer = page
        if (channel.url in lockedChannelUrls) {
            pendingLockedChannel = channel
            childPinEntry = ""
            childPinError = ""
            showChildPinDialog = true
        } else selected = channel
    }
    fun closeSelectedPlayer() {
        selected = null
        page = pageBeforePlayer
    }
    var showAdd by remember { mutableStateOf(false) }
    var showSchedule by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<Channel?>(null) }
    val scheduledRecordings = remember {
        mutableStateListOf<ScheduledRecording>().apply {
            runCatching {
                val stored = JSONArray(prefs.getString("scheduled_recordings", "[]") ?: "[]")
                for (i in 0 until stored.length()) {
                    val item = stored.getJSONObject(i)
                    add(ScheduledRecording(item.optString("name"), item.optString("url"),
                        item.optLong("startMillis"), item.optInt("durationMinutes", 60)))
                }
            }
        }
    }
    fun saveScheduledRecordings() {
        val stored = JSONArray()
        scheduledRecordings.forEach { item ->
            stored.put(JSONObject().put("name", item.name).put("url", item.url)
                .put("startMillis", item.startMillis).put("durationMinutes", item.durationMinutes))
        }
        prefs.edit().putString("scheduled_recordings", stored.toString()).apply()
    }
    var brightness by remember { mutableFloatStateOf(0.75f) }
    var useExternalPlayer by remember { mutableStateOf(prefs.getBoolean("external_player_default", false)) }
    var rememberPlayerChoice by remember { mutableStateOf(false) }
    var schedules by remember { mutableStateOf(prefs.getString("schedules", "") ?: "") }
    var themeMode by remember { mutableStateOf(prefs.getString("theme_mode", "dark") ?: "dark") }
    var appLanguage by remember { mutableStateOf(prefs.getString("app_language", "fa") ?: "fa") }
    var liveDubbingEnabled by remember { mutableStateOf(prefs.getBoolean("live_dubbing_enabled", true)) }
    var keepOriginalAudio by remember { mutableStateOf(prefs.getBoolean("live_dubbing_original", true)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "live_dubbing_enabled" -> liveDubbingEnabled = prefs.getBoolean("live_dubbing_enabled", true)
                "live_dubbing_original" -> keepOriginalAudio = prefs.getBoolean("live_dubbing_original", true)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when (themeMode) { "light" -> false; "system" -> systemDark; else -> true }
    val selectedPalette = when (themeMode) {
        "gold_gloss" -> listOf(Color(0xFFFFD76A), Color(0xFF050505), Color(0xFF17130A), Color(0xFFFFF8E6), Color(0xFFE5D4A8), Color(0xFFAD9664))
        "silver_gloss" -> listOf(Color(0xFFE4EDF7), Color(0xFF080B10), Color(0xFF1B222C), Color(0xFFF5F8FC), Color(0xFFC7D0DC), Color(0xFF8793A3))
        "ocean" -> listOf(Color(0xFF48C8FF), Color(0xFF071827), Color(0xFF102B40), Color(0xFFEAF7FF), Color(0xFFB7D5E6), Color(0xFF7897AA))
        "emerald" -> listOf(Color(0xFF45D6A0), Color(0xFF071B17), Color(0xFF102B24), Color(0xFFE9FFF5), Color(0xFFB7DCCB), Color(0xFF789C8D))
        "purple" -> listOf(Color(0xFFB99AFF), Color(0xFF130D22), Color(0xFF251936), Color(0xFFF5EEFF), Color(0xFFD0C0E8), Color(0xFF9988B2))
        "ruby" -> listOf(Color(0xFFFF718B), Color(0xFF200D15), Color(0xFF351923), Color(0xFFFFF0F2), Color(0xFFE6BEC6), Color(0xFFAD8992))
        "sunset" -> listOf(Color(0xFFFFA45B), Color(0xFF21130D), Color(0xFF382216), Color(0xFFFFF4E9), Color(0xFFE7CBB2), Color(0xFFB3957C))
        "graphite" -> listOf(Color(0xFFB7C3D0), Color(0xFF101419), Color(0xFF202832), Color(0xFFF1F5F9), Color(0xFFC4CDD7), Color(0xFF8D99A8))
        "rainbow" -> listOf(Color(0xFF64D8FF), Color(0xFF090D18), Color(0xFF151B2B), Color(0xFFF5F7FF), Color(0xFFC8D1E8), Color(0xFF8995B5))
        "light" -> listOf(Color(0xFF9A6818), Color(0xFFF5F3EE), Color(0xFFFFFFFF), Color(0xFF20232A), Color(0xFF555B66), Color(0xFF707782))
        "system" -> if (systemDark) listOf(Color(0xFFD6AD62), Color(0xFF0B0D13), Color(0xFF171B26), Color(0xFFF5F1E8), Color.LightGray, Color.Gray)
                    else listOf(Color(0xFF9A6818), Color(0xFFF5F3EE), Color(0xFFFFFFFF), Color(0xFF20232A), Color(0xFF555B66), Color(0xFF707782))
        "dark" -> listOf(Color(0xFFFFD76A), Color(0xFF050505), Color(0xFF17130A), Color(0xFFFFF8E6), Color(0xFFE5D4A8), Color(0xFFAD9664))
        else -> listOf(Color(0xFFD6AD62), Color(0xFF0B0D13), Color(0xFF171B26), Color(0xFFF5F1E8), Color.LightGray, Color.Gray)
    }

    SideEffect {
        val nextGold = selectedPalette[0]
        val nextBackground = selectedPalette[1]
        val nextPanel = selectedPalette[2]
        val nextText = selectedPalette[3]
        val nextSecondary = selectedPalette[4]
        val nextMuted = selectedPalette[5]
        if (Gold != nextGold) Gold = nextGold
        if (Background != nextBackground) Background = nextBackground
        if (Panel != nextPanel) Panel = nextPanel
        if (TextMain != nextText) TextMain = nextText
        if (SecondaryText != nextSecondary) SecondaryText = nextSecondary
        if (MutedText != nextMuted) MutedText = nextMuted
    }

    val refreshChannels: (String) -> Unit = { requestedKind ->
        if (!isRefreshingChannels) {
            isRefreshingChannels = true
            refreshScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val sourceUrl = if (requestedKind == "رادیو") REMOTE_RADIO_PLAYLIST else REMOTE_TV_PLAYLIST
                        val connection = (URL(sourceUrl).openConnection() as HttpURLConnection)
                        connection.connectTimeout = 15000
                        connection.readTimeout = 30000
                        connection.requestMethod = "GET"
                        connection.setRequestProperty("User-Agent", "SALAR-TV-Android/1.3")
                        connection.setRequestProperty("Cache-Control", "no-cache")
                        try {
                            val code = connection.responseCode
                            if (code !in 200..299) error("دریافت فهرست ناموفق بود؛ HTTP $code")
                            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            require(body.trimStart().startsWith("#EXTM3U", ignoreCase = true)) { "پاسخ سرور، فهرست معتبر M3U نیست." }
                            var parsed = parseM3u(body).filter { it.kind == requestedKind && (it.url.startsWith("https://") || it.url.startsWith("http://")) }
                            if (requestedKind == "تلویزیون") {
                                // Telewebion requires a per-channel Bearer token and Referer
                                // for the master, variant playlists and media segments.
                                runCatching {
                                    val authConnection = (URL(REMOTE_TELEWEBION_AUTH_PLAYLIST).openConnection() as HttpURLConnection)
                                    authConnection.connectTimeout = 15000
                                    authConnection.readTimeout = 30000
                                    authConnection.setRequestProperty("User-Agent", "Mozilla/5.0 SALAR-TV-Android/1.4")
                                    authConnection.setRequestProperty("Cache-Control", "no-cache")
                                    try {
                                        val authCode = authConnection.responseCode
                                        if (authCode !in 200..299) error("Telewebion auth playlist HTTP $authCode")
                                        val authBody = authConnection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                                        val authByUrl = parseM3u(authBody).filter { it.httpHeaders.isNotEmpty() }
                                            .associate { it.url.trim().lowercase(Locale.ROOT) to it.httpHeaders }
                                        parsed = parsed.map { channel ->
                                            val headers = authByUrl[channel.url.trim().lowercase(Locale.ROOT)]
                                            if (headers.isNullOrEmpty()) channel else channel.copy(httpHeaders = headers)
                                        }
                                    } finally { authConnection.disconnect() }
                                }
                            }
                            require(parsed.isNotEmpty()) { "هیچ شبکه معتبری در فهرست دریافتی پیدا نشد." }
                            parsed
                        } finally { connection.disconnect() }
                    }
                }
                try {
                    result.onSuccess { remote ->
                        fun channelIdentity(channel: Channel): String =
                            channel.kind + "|" + channel.name.lowercase(Locale.ROOT)
                                .replace(Regex("[^\\p{L}\\p{N}]"), "")

                        val remoteByUrl = remote.filter { it.url.isNotBlank() }
                            .associateBy { it.url.trim().lowercase(Locale.ROOT) }
                        val remoteByIdentity = remote.filter { it.url.isNotBlank() }
                            .associateBy { channelIdentity(it) }
                        var updated = 0
                        val existingUrls = channels.map { it.url.trim().lowercase(Locale.ROOT) }.toMutableSet()
                        val existingIdentities = channels.map { channelIdentity(it) }.toMutableSet()

                        // A provider may rotate a stream URL without changing the channel.
                        // Match by URL first, then stable channel name; replace the old URL
                        // while preserving the user's favorite flag and custom-only entries.
                        channels.indices.forEach { index ->
                            val current = channels[index]
                            if (current.kind == requestedKind) {
                                val latest = remoteByUrl[current.url.trim().lowercase(Locale.ROOT)]
                                    ?: remoteByIdentity[channelIdentity(current)]
                                if (latest != null) {
                                    existingUrls.remove(current.url.trim().lowercase(Locale.ROOT))
                                    existingUrls.add(latest.url.trim().lowercase(Locale.ROOT))
                                    channels[index] = current.copy(
                                        name = latest.name,
                                        url = latest.url,
                                        country = latest.country,
                                        logoUrl = latest.logoUrl,
                                        groupTitle = latest.groupTitle,
                                        favorite = current.favorite,
                                        vpnRequired = latest.vpnRequired,
                                        httpHeaders = latest.httpHeaders.ifEmpty { current.httpHeaders }
                                    )
                                    updated++
                                }
                            }
                        }

                        val fresh = remote.filter { channel ->
                            val normalizedUrl = channel.url.trim().lowercase(Locale.ROOT)
                            val identity = channelIdentity(channel)
                            normalizedUrl.isNotBlank() &&
                                identity !in existingIdentities &&
                                existingUrls.add(normalizedUrl) &&
                                existingIdentities.add(identity)
                        }
                        channels.addAll(fresh)
                        // If a channel was opened while the auth playlist was still loading,
                        // replace the selected snapshot too. Otherwise the player keeps the
                        // old header-less Channel object even after the directory is refreshed.
                        selected?.let { active ->
                            val refreshedSelection = channels.firstOrNull {
                                it.url.trim().equals(active.url.trim(), ignoreCase = true)
                            } ?: channels.firstOrNull { channelIdentity(it) == channelIdentity(active) }
                            if (refreshedSelection != null) selected = refreshedSelection
                        }
                        saveChannels()
                        val refreshedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"))
                        lastChannelRefresh = refreshedAt
                        prefs.edit()
                            .putString("last_channel_refresh", refreshedAt)
                            .putLong("last_auto_refresh_${requestedKind}", System.currentTimeMillis())
                            .apply()
                        val message = when {
                            fresh.isNotEmpty() && updated > 0 -> "${fresh.size} شبکه جدید اضافه و اطلاعات ${updated} شبکه به‌روز شد."
                            fresh.isNotEmpty() -> "${fresh.size} شبکه جدید اضافه شد."
                            updated > 0 -> "اطلاعات ${updated} شبکه به‌روز شد؛ شبکه جدیدی نبود."
                            else -> "فهرست دریافت و بررسی شد؛ تغییری در شبکه‌ها پیدا نشد."
                        }
                        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                    }.onFailure { error ->
                        android.widget.Toast.makeText(context, "بروزرسانی انجام نشد؛ فهرست قبلی حفظ شد. ${error.message ?: "خطای اتصال"}",
                            android.widget.Toast.LENGTH_LONG).show()
                    }
                } finally {
                    isRefreshingChannels = false
                }
            }
        }
    }

    LaunchedEffect(page) {
        val requestedKind = when {
            page == "رادیو" -> "رادیو"
            page == "تلویزیون" || page.startsWith("کشور:") -> "تلویزیون"
            else -> null
        }
        if (requestedKind != null) {
            val lastAutoRefresh = prefs.getLong("last_auto_refresh_${requestedKind}", 0L)
            val refreshInterval = 6L * 60L * 60L * 1000L
            if (System.currentTimeMillis() - lastAutoRefresh >= refreshInterval) {
                refreshChannels(requestedKind)
            }
        }
    }

    val trackSelector = remember { DefaultTrackSelector(context) }
    // Keep the resolver's channel headers current; the player itself is remembered.
    val selectedChannelState = rememberUpdatedState(selected)
    val player = remember {
        // Some Azerbaijani providers require a browser-like User-Agent and a
        // channel-site Referer. Apply these only to the matching hosts so
        // unrelated channels keep their normal request behavior.
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
        val baseFactory = DefaultDataSource.Factory(context, httpFactory)
        val resolvingFactory = ResolvingDataSource.Factory(baseFactory) { dataSpec ->
            val host = dataSpec.uri.host?.lowercase().orEmpty()
            val channelHeaders = selectedChannelState.value?.httpHeaders.orEmpty()
            val path = dataSpec.uri.path.orEmpty().lowercase()
            val referer = when {
                host == "tvstream.az" || host.endsWith(".tvstream.az") -> "https://tvstream.az/"
                host == "atv.az" || host.endsWith(".atv.az") -> "https://atv.az/"
                host == "itv.az" || host.endsWith(".itv.az") || host.endsWith(".connect.az") -> "https://itv.az/"
                host == "operativmm.az" || host.endsWith(".operativmm.az") -> "https://operativmm.az/"
                host == "ncdn.telewebion.ir" || host.endsWith(".telewebion.ir") -> "https://telewebion.ir/"
                // Turkish broadcaster CDNs may reject non-browser media requests
                // unless the channel's own website is supplied as Referer/Origin.
                host.contains("demiroren") && host.endsWith(".daioncdn.net") -> "https://www.kanald.com.tr/"
                host.contains("dogus") && host.endsWith(".daioncdn.net") -> "https://www.startv.com.tr/"
                host.contains("ciner") && host.endsWith(".daioncdn.net") -> "https://www.showtv.com.tr/"
                host.startsWith("kanal7-live.") && host.endsWith(".daioncdn.net") -> "https://www.kanal7.com/"
                host.endsWith(".turknet.ercdn.net") && path.contains("/nowtv/") -> "https://www.nowtv.com.tr/"
                host.endsWith(".turknet.ercdn.net") && path.contains("/atv/") -> "https://www.atv.com.tr/"
                host.endsWith(".turknet.ercdn.net") && path.contains("/ahaber/") -> "https://www.ahaber.com.tr/"
                host.endsWith(".turknet.ercdn.net") && path.contains("/aspor/") -> "https://www.aspor.com.tr/"
                host.endsWith(".turknet.ercdn.net") && path.contains("/a2tv/") -> "https://www.a2tv.com.tr/"
                host == "turkmedya-live.ercdn.net" -> "https://www.tv360.com.tr/"
                else -> null
            }
            if (referer == null && channelHeaders.isEmpty()) dataSpec else {
                val headers = dataSpec.httpRequestHeaders.toMutableMap()
                headers.putAll(channelHeaders)
                if (referer != null) {
                    headers.putIfAbsent("Referer", referer)
                    headers.putIfAbsent("Origin", referer.trimEnd('/'))
                }
                dataSpec.buildUpon().setHttpRequestHeaders(headers).build()
            }
        }
        ExoPlayer.Builder(context)
            // Explicit MEDIA usage is required for reliable Android playback-capture matching.
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolvingFactory))
            // Keep a useful reserve of media data for brief drops in bandwidth.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(60_000, 120_000, 2_500, 5_000)
                    .build()
            )
            .build()
    }
    val backgroundRadioEnabledState = rememberUpdatedState(backgroundRadioEnabled)
    LaunchedEffect(backgroundRadioEnabled, backgroundRadioActive) {
        if (!backgroundRadioEnabled && backgroundRadioActive && selected == null) {
            player.pause()
            player.clearMediaItems()
            backgroundRadioActive = false
        }
    }
    LaunchedEffect(trackSelector, weakInternetMode) {
        // Cap adaptive HLS selection in weak-network mode. This only helps when
        // the stream actually publishes multiple renditions; it cannot invent one.
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setMaxVideoBitrate(if (weakInternetMode) 700_000 else Int.MAX_VALUE)
                .build()
        )
    }
    LaunchedEffect(player, liveDubbingEnabled, keepOriginalAudio, selected?.kind) {
        // Live dubbing gain applies to TV playback only; radio has its own user-controlled volume.
        if (selected?.kind != "رادیو") {
            player.volume = if (liveDubbingEnabled && !keepOriginalAudio) 0.25f else 1f
        }
    }
    BackHandler(enabled = !isInPip && (selected != null || page != "خانه" || pageHistory.isNotEmpty())) {
        if (selected != null) {
            closeSelectedPlayer()
        } else if (pageHistory.isNotEmpty()) {
            handlingBackNavigation = true
            page = pageHistory.removeAt(pageHistory.lastIndex)
        } else {
            page = "خانه"
        }
    }

    DisposableEffect(player, selected?.url) {
        val leavingSelection = selected
        onDispose {
            val nextSelection = selectedChannelState.value
            if (nextSelection != null || leavingSelection?.kind != "رادیو" || !backgroundRadioEnabledState.value) {
                player.pause()
                player.clearMediaItems()
                backgroundRadioActive = false
            } else {
                backgroundRadioActive = true
            }
        }
    }

    DisposableEffect(player) {
        (context as? MainActivity)?.activePlayer = player
        onDispose {
            val activity = context as? MainActivity
            if (activity?.activePlayer === player) activity.activePlayer = null
            player.release()
        }
    }

    // PiP must render only the video surface. The normal app scaffold and all controls
    // are removed while the Activity is in picture-in-picture mode.
    if (isInPip && selected != null && selected!!.kind != "وب" && !useExternalPlayer) {
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply {
                this.player = player
                useController = false
                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                setKeepContentOnPlayerReset(true)
            } },
            update = { view ->
                if (view.player !== player) view.player = player
                view.useController = false
                view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize()
        )
        return
    }

    var selectedM3uName by remember { mutableStateOf("") }
    var m3uInputMode by remember { mutableStateOf("file") }
    var m3uUrl by remember { mutableStateOf("") }
    var m3uUrlBusy by remember { mutableStateOf(false) }
    var m3uUrlStatus by remember { mutableStateOf("") }
    val m3uLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment ?: "playlist.m3u"
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("خواندن فایل انتخاب‌شده ممکن نشد.")
            val parsed = parseM3u(content)
            require(parsed.isNotEmpty()) { "فایل انتخاب‌شده شبکه قابل‌شناسایی ندارد یا قالب M3U آن معتبر نیست." }
            val existing = channels.map { it.url }.toSet()
            val fresh = parsed.filter { it.url !in existing }
            channels.addAll(fresh)
            saveChannels()
            selectedM3uName = "$displayName • ${fresh.size} شبکه اضافه شد"
            android.widget.Toast.makeText(context, "فایل وارد شد؛ ${fresh.size} شبکه جدید اضافه شد.", android.widget.Toast.LENGTH_LONG).show()
        }.onFailure { error ->
            android.widget.Toast.makeText(context, error.message ?: "خطا در واردکردن فایل M3U", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) runCatching {
            val backup = JSONObject()
                .put("format", "SALAR-TV-BACKUP")
                .put("version", 1)
                .put("channels", JSONArray(prefs.getString("channels", "[]") ?: "[]"))
                .put("schedules", prefs.getString("schedules", "") ?: "")
                .put("scheduled_recordings", prefs.getString("scheduled_recordings", "[]") ?: "[]")
                .put("external_player_default", prefs.getBoolean("external_player_default", false))
                .put("theme_mode", prefs.getString("theme_mode", "dark") ?: "dark")
            context.contentResolver.openOutputStream(uri)?.use { it.write(backup.toString(2).toByteArray(Charsets.UTF_8)) }
                ?: error("ساخت فایل پشتیبان ممکن نشد.")
            android.widget.Toast.makeText(context, "نسخه پشتیبان ذخیره شد.", android.widget.Toast.LENGTH_LONG).show()
        }.onFailure { error ->
            android.widget.Toast.makeText(context, error.message ?: "خطا در پشتیبان‌گیری", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val backupImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("خواندن فایل پشتیبان ممکن نشد.")
            val backup = JSONObject(raw)
            require(backup.optString("format") == "SALAR-TV-BACKUP") { "این فایل، پشتیبان معتبر SALAR TV نیست." }
            val restored = backup.optJSONArray("channels") ?: JSONArray()
            channels.clear()
            for (i in 0 until restored.length()) {
                val o = restored.getJSONObject(i)
                channels.add(Channel(o.optString("name"), o.optString("url"), o.optString("country", "سایر"),
                    o.optString("kind", "تلویزیون"), o.optBoolean("favorite"), o.optString("logoUrl"), o.optString("groupTitle")))
            }
            saveChannels()
            prefs.edit()
                .putString("schedules", backup.optString("schedules", ""))
                .putString("scheduled_recordings", backup.optString("scheduled_recordings", "[]"))
                .putBoolean("external_player_default", backup.optBoolean("external_player_default", false))
                .putString("theme_mode", backup.optString("theme_mode", "dark"))
                .apply()
            themeMode = backup.optString("theme_mode", "dark")
            android.widget.Toast.makeText(context, "شبکه‌ها و تنظیمات پشتیبان بازیابی شدند.", android.widget.Toast.LENGTH_LONG).show()
        }.onFailure { error ->
            android.widget.Toast.makeText(context, error.message ?: "بازیابی پشتیبان ناموفق بود.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(LocalDensity.current.density, appFontScale)) {
    MaterialTheme(
        colorScheme = if (useDarkTheme) darkColorScheme(
            primary = Gold, background = Background, surface = Panel,
            onPrimary = Color.Black, onBackground = TextMain, onSurface = TextMain
        ) else lightColorScheme(
            primary = Gold, background = Background, surface = Panel,
            onPrimary = Color.White, onBackground = TextMain, onSurface = TextMain
        )
    ) {
        Scaffold(
            containerColor = Background,
            topBar = {
                if (page != "چندنمایی" && selected == null) {
                    TopAppBar(
                        title = {
                            Column {
                                Text("SALAR TV", color = Gold, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                Text("تلویزیون و رادیوی جهان", color = SecondaryText, fontSize = 10.sp)
                            }
                        },
                        actions = {
                            IconButton(onClick = { page = "افزودن منابع" }) {
                                Icon(Icons.Default.AddLink, "افزودن لینک", tint = Gold)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
                    )
                }
            },
            bottomBar = {
                if (page != "چندنمایی" && selected == null) {
                    NavigationBar(containerColor = Panel, contentColor = Gold) {
                        listOf("خانه" to Icons.Default.Home, "تلویزیون" to Icons.Default.Tv,
                            "رادیو" to Icons.Default.Radio, "علاقه‌مندی‌ها" to Icons.Default.Favorite,
                            "بیشتر" to Icons.Default.MoreHoriz).forEach { (label, icon) ->
                            val shownLabel = navigationLabel(label, appLanguage)
                            NavigationBarItem(
                                selected = page == label,
                                onClick = { page = label },
                                icon = { Icon(icon, shownLabel) },
                                label = { Text(shownLabel, fontSize = 10.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Gold, selectedTextColor = Gold,
                                    indicatorColor = Color(0xFF343020), unselectedIconColor = MutedText
                                )
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().then(if (page == "چندنمایی") Modifier else Modifier.padding(16.dp))) {
                if (selected != null) {
                    if (selected!!.kind != "رادیو") {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = { closeSelectedPlayer() }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "بازگشت", tint = Gold)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(selected!!.name, color = Gold, fontWeight = FontWeight.Bold,
                                fontSize = 16.sp, maxLines = 1)
                            Text(
                                listOf(selected!!.country, selected!!.groupTitle).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "SALAR TV" },
                                color = SecondaryText, fontSize = 10.sp, maxLines = 1
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF153D32),
                            contentColor = Color(0xFF66E0AD)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Default.FiberManualRecord, contentDescription = null, modifier = Modifier.size(8.dp))
                                Text(if (selected!!.kind == "وب") "آنلاین" else "پخش زنده", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    }
                    if (selected!!.kind != "وب" && selected!!.kind != "رادیو") {
                        Text("انتخاب پخش‌کننده", color = Gold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !useExternalPlayer, onClick = { useExternalPlayer = false; if (rememberPlayerChoice) prefs.edit().putBoolean("external_player_default", false).apply() },
                                label = { Text("پخش‌کننده داخلی") },
                                leadingIcon = { Icon(Icons.Default.PlayCircle, null) })
                            FilterChip(selected = useExternalPlayer, onClick = { useExternalPlayer = true; if (rememberPlayerChoice) prefs.edit().putBoolean("external_player_default", true).apply() },
                                label = { Text("پخش‌کننده خارجی") },
                                leadingIcon = { Icon(Icons.Default.OpenInNew, null) })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("ذخیره به‌عنوان انتخاب پیش‌فرض", color = SecondaryText, fontSize = 12.sp,
                                modifier = Modifier.weight(1f))
                            Switch(checked = rememberPlayerChoice,
                                onCheckedChange = {
                                    rememberPlayerChoice = it
                                    if (it) prefs.edit().putBoolean("external_player_default", useExternalPlayer).apply()
                                    else prefs.edit().remove("external_player_default").apply()
                                })
                        }
                    }
                    if (selected!!.kind == "رادیو") {
                        val radioStations = channels.filter { it.kind == "رادیو" }
                        val currentIndex = radioStations.indexOfFirst { it.url == selected!!.url }
                        RadioPlayerScreen(
                            channel = selected!!, player = player,
                            useExternalPlayer = useExternalPlayer,
                            onExternalPlayerChange = { enabled ->
                                useExternalPlayer = enabled
                                if (rememberPlayerChoice) prefs.edit().putBoolean("external_player_default", enabled).apply()
                            },
                            rememberPlayerChoice = rememberPlayerChoice,
                            onRememberPlayerChoiceChange = { enabled ->
                                rememberPlayerChoice = enabled
                                if (enabled) prefs.edit().putBoolean("external_player_default", useExternalPlayer).apply()
                                else prefs.edit().remove("external_player_default").apply()
                            },
                            onBack = { closeSelectedPlayer() },
                            onFavorite = { toggleFavorite(channels, selected!!, ::saveChannels) },
                            onPrevious = { if (currentIndex > 0) selectChannel(radioStations[currentIndex - 1]) },
                            onNext = { if (currentIndex >= 0 && currentIndex < radioStations.lastIndex) selectChannel(radioStations[currentIndex + 1]) }
                        )
                    } else if (selected!!.kind == "وب") {
                        val webUrl = selected!!.url
                        AndroidView(
                            factory = { ctx ->
                                android.webkit.WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    settings.loadsImagesAutomatically = true
                                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    webViewClient = object : android.webkit.WebViewClient() {
                                        override fun onReceivedError(
                                            view: android.webkit.WebView,
                                            request: android.webkit.WebResourceRequest,
                                            error: android.webkit.WebResourceError
                                        ) {
                                            if (request.isForMainFrame) {
                                                android.widget.Toast.makeText(ctx, "بارگذاری صفحه پخش ناموفق بود؛ اتصال اینترنت یا دسترسی منطقه‌ای را بررسی کن.", android.widget.Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                    val hostActivity = ctx as? android.app.Activity
                                    val originalUiFlags = hostActivity?.window?.decorView?.systemUiVisibility ?: 0
                                    webChromeClient = object : android.webkit.WebChromeClient() {
                                        private var fullscreenView: android.view.View? = null
                                        private var fullscreenCallback: android.webkit.WebChromeClient.CustomViewCallback? = null
                                        override fun onShowCustomView(view: android.view.View, callback: android.webkit.WebChromeClient.CustomViewCallback) {
                                            val decor = hostActivity?.window?.decorView as? android.widget.FrameLayout
                                            if (decor == null || fullscreenView != null) {
                                                callback.onCustomViewHidden()
                                                return
                                            }
                                            fullscreenView = view
                                            fullscreenCallback = callback
                                            decor.addView(view, android.widget.FrameLayout.LayoutParams(
                                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                            ))
                                            hostActivity?.window?.decorView?.systemUiVisibility =
                                                (android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                                                    or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                                    or android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
                                        }
                                        override fun onHideCustomView() {
                                            val decor = hostActivity?.window?.decorView as? android.widget.FrameLayout
                                            fullscreenView?.let { decor?.removeView(it) }
                                            fullscreenView = null
                                            hostActivity?.window?.decorView?.systemUiVisibility = originalUiFlags
                                            fullscreenCallback?.onCustomViewHidden()
                                            fullscreenCallback = null
                                        }
                                    }
                                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    loadUrl(webUrl)
                                }
                            },
                            update = { view -> if (view.url != webUrl) view.loadUrl(webUrl) },
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        )
                        Text("صفحهٔ پخش رسمی درون برنامه باز می‌شود؛ دکمهٔ تمام‌صفحهٔ ویدئو نیز پشتیبانی می‌شود. دسترسی نهایی به وضعیت پخش منبع و اینترنت بستگی دارد.",
                            color = SecondaryText, fontSize = 11.sp)
                    } else if (!useExternalPlayer) {
                        var playerMenuExpanded by remember(selectedPlaybackUrl) { mutableStateOf(false) }
                        var showPlayerFullscreen by remember(selectedPlaybackUrl) { mutableStateOf(false) }
                        var recordingActive by remember(selectedPlaybackUrl) { mutableStateOf(false) }
                        var playerLandscape by remember(selected!!.url) { mutableStateOf(false) }
                        var showLiveSpeechTranslation by remember { mutableStateOf(prefs.getBoolean("live_speech_translation_enabled", true)) }
                        var liveSpeechSubtitle by remember(selected!!.url) { mutableStateOf("") }
                        var showSubtitleTranslation by remember(selected!!.url) { mutableStateOf(prefs.getBoolean("live_subtitle_enabled", true)) }
                        var showSubtitleDialog by remember(selected!!.url) { mutableStateOf(false) }
                        var showQualityDialog by remember(selected!!.url) { mutableStateOf(false) }
                        var qualityChoices by remember(selected!!.url) { mutableStateOf(emptyList<VideoQualityChoice>()) }
                        var showDubbingDialog by remember(selected!!.url) { mutableStateOf(false) }
                        var showPlayerHelp by remember(selected!!.url) { mutableStateOf(false) }
                        var playbackError by remember(selected!!.url) { mutableStateOf("") }
                        DisposableEffect(player, selectedPlaybackUrl) {
                            val listener = object : Player.Listener {
                                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                                    // Keep diagnostics useful without exposing URL query tokens.
                                    val details = buildString {
                                        append("خطای پخش: ${error.errorCodeName}")
                                        append("\nپیام: ${error.message ?: "جزئیات موجود نیست"}")
                                        var cause: Throwable? = error
                                        var depth = 0
                                        while (cause != null && depth < 6) {
                                            if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                                                append("\nکد پاسخ سرور: ${cause.responseCode} ${cause.responseMessage.orEmpty()}")
                                                val safeUri = runCatching { cause.dataSpec.uri.buildUpon().clearQuery().build().toString() }.getOrDefault("نامشخص")
                                                append("\nنشانی درخواست: $safeUri")
                                            } else if (depth > 0) {
                                                append("\nعلت $depth: ${cause.javaClass.simpleName}: ${cause.message ?: "بدون پیام"}")
                                            }
                                            cause = cause.cause
                                            depth++
                                        }
                                    }
                                    playbackError = details
                                }
                                override fun onPlaybackStateChanged(playbackState: Int) {
                                    if (playbackState == Player.STATE_READY) playbackError = ""
                                }
                            }
                            player.addListener(listener)
                            onDispose { player.removeListener(listener) }
                        }
                        var subtitleChoices by remember(selected!!.url) { mutableStateOf(emptyList<SubtitleChoice>()) }
                        var menuDubbingEnabled by remember { mutableStateOf(prefs.getBoolean("live_dubbing_enabled", true)) }
                        var menuSubtitleEnabled by remember { mutableStateOf(prefs.getBoolean("live_subtitle_enabled", true)) }
                        var menuDubbingVoice by remember { mutableStateOf(if (prefs.getString("live_dubbing_voice", "زیر") == "بم" || prefs.getString("live_dubbing_voice", "") == "مرد") "بم" else "زیر") }
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                            AndroidView(
                                factory = { ctx -> PlayerView(ctx).apply {
                                    this.player = player
                                    useController = true
                                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    setKeepContentOnPlayerReset(true)
                                } },
                                update = { view ->
                                    if (view.player !== player) view.player = player
                                    view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    view.subtitleView?.visibility = android.view.View.VISIBLE
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                            if (playbackError.isNotBlank()) {
                                Column(
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                        .background(Color(0xDD3A1717)).padding(8.dp)
                                ) {
                                    Text(playbackError, color = Color.White, fontSize = 11.sp)
                                    Text("این پیام را برای بررسی خطای پخش نگه دارید.", color = Color(0xFFFFCC80), fontSize = 10.sp)
                                }
                            }
                            if (showLiveSpeechTranslation && liveSpeechSubtitle.isNotBlank()) {
                                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 38.dp)
                                    .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(liveSpeechSubtitle, color = Color.White, fontSize = 15.sp,
                                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                                IconButton(
                                    onClick = { playerMenuExpanded = true },
                                    modifier = Modifier.background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(50))
                                ) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "تنظیمات پخش", tint = Color.White)
                                }
                                DropdownMenu(expanded = playerMenuExpanded, onDismissRequest = { playerMenuExpanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text(if (showPlayerFullscreen) "خروج از تمام‌صفحه" else "نمایش تمام‌صفحه") },
                                        leadingIcon = { Icon(if (showPlayerFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, null) },
                                        onClick = { showPlayerFullscreen = !showPlayerFullscreen; playerMenuExpanded = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (playerLandscape) "چرخش به حالت عمودی" else "چرخش به حالت افقی") },
                                        leadingIcon = { Icon(Icons.Default.ScreenRotation, null) },
                                        onClick = {
                                            val activity = context as? MainActivity
                                            playerLandscape = !playerLandscape
                                            activity?.requestedOrientation = if (playerLandscape)
                                                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                            playerMenuExpanded = false
                                        }
                                    )
                                    if (!(selectedPlaybackUrl ?: selected!!.url).contains("iranintl.com", ignoreCase = true)) {
                                        DropdownMenuItem(
                                            text = { Text(if (recordingActive) "توقف ضبط شبکه" else "شروع ضبط شبکه") },
                                            leadingIcon = { Icon(if (recordingActive) Icons.Default.Stop else Icons.Default.FiberManualRecord, null) },
                                            onClick = {
                                                if (recordingActive) {
                                                    context.stopService(Intent(context, HlsRecorderService::class.java))
                                                    recordingActive = false
                                                    android.widget.Toast.makeText(context, "درخواست توقف ضبط ارسال شد.", android.widget.Toast.LENGTH_SHORT).show()
                                                } else {
                                                    val recordIntent = Intent(context, HlsRecorderService::class.java).apply {
                                                        putExtra("name", selected!!.name)
                                                        putExtra("url", selectedPlaybackUrl ?: selected!!.url)
                                                        putExtra("duration", 360)
                                                    }
                                                    runCatching {
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(recordIntent)
                                                        else context.startService(recordIntent)
                                                        recordingActive = true
                                                        android.widget.Toast.makeText(context, "ضبط شبکه آغاز شد.", android.widget.Toast.LENGTH_LONG).show()
                                                    }.onFailure {
                                                        android.widget.Toast.makeText(context, "شروع ضبط ممکن نشد: " + (it.message ?: "خطای سرویس"), android.widget.Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                                playerMenuExpanded = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("زمان‌بندی ضبط همین شبکه") },
                                            leadingIcon = { Icon(Icons.Default.CalendarMonth, null) },
                                            onClick = { showSchedule = true; playerMenuExpanded = false }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("فایل‌های ضبط‌شده") },
                                        leadingIcon = { Icon(Icons.Default.VideoLibrary, null) },
                                        onClick = { page = "ضبط‌ها"; playerMenuExpanded = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("کیفیت تصویر") },
                                        leadingIcon = { Icon(Icons.Default.HighQuality, null) },
                                        onClick = {
                                            qualityChoices = buildList {
                                                player.currentTracks.groups.forEachIndexed { groupIndex, group ->
                                                    if (group.type == androidx.media3.common.C.TRACK_TYPE_VIDEO) {
                                                        for (trackIndex in 0 until group.length) {
                                                            if (group.isTrackSupported(trackIndex)) {
                                                                val format = group.getTrackFormat(trackIndex)
                                                                val height = format.height
                                                                val width = format.width
                                                                val label = if (height > 0) "${height}p" else if (width > 0) "${width}p" else "کیفیت نامشخص"
                                                                add(VideoQualityChoice(groupIndex, trackIndex, label))
                                                            }
                                                        }
                                                    }
                                                }
                                            }.distinctBy { it.label }.sortedByDescending { it.label.removeSuffix("p").toIntOrNull() ?: 0 }
                                            showQualityDialog = true
                                            playerMenuExpanded = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("انتخاب زیرنویس") },
                                        leadingIcon = { Icon(Icons.Default.Subtitles, null) },
                                        onClick = {
                                            subtitleChoices = buildList {
                                                player.currentTracks.groups.forEachIndexed { groupIndex, group ->
                                                    if (group.type == androidx.media3.common.C.TRACK_TYPE_TEXT) {
                                                        for (trackIndex in 0 until group.length) {
                                                            if (group.isTrackSupported(trackIndex)) {
                                                                val format = group.getTrackFormat(trackIndex)
                                                                val language = format.language?.takeIf { it.isNotBlank() } ?: "بدون نام"
                                                                val label = format.label?.takeIf { it.isNotBlank() } ?: language
                                                                add(SubtitleChoice(groupIndex, trackIndex, label))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            showSubtitleDialog = true
                                            playerMenuExpanded = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("پخش چندنمایی") },
                                        leadingIcon = { Icon(Icons.Default.GridView, null) },
                                        onClick = {
                                            playerMenuExpanded = false
                                            selected = null
                                            page = "چندنمایی"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("تنظیمات دوبله") },
                                        leadingIcon = { Icon(Icons.Default.Translate, null) },
                                        onClick = { showDubbingDialog = true; playerMenuExpanded = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("راهنمای زیرنویس و دوبله") },
                                        leadingIcon = { Icon(Icons.Default.HelpOutline, null) },
                                        onClick = { showPlayerHelp = true; playerMenuExpanded = false }
                                    )
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            @Composable
                            fun PlayerTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, action: () -> Unit) {
                                Surface(
                                    modifier = Modifier.weight(1f).clickable(onClick = action),
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (active) Gold.copy(alpha = 0.18f) else Panel,
                                    contentColor = if (active) Gold else TextMain,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Gold.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f))
                                ) {
                                    Column(
                                        Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(icon, contentDescription = label, modifier = Modifier.size(19.dp))
                                        Text(label, fontSize = 9.sp, maxLines = 1)
                                    }
                                }
                            }
                            PlayerTool(Icons.Default.Subtitles, "ترجمه زیرنویس", showSubtitleTranslation) {
                                showSubtitleTranslation = !showSubtitleTranslation
                                prefs.edit().putBoolean("live_subtitle_enabled", showSubtitleTranslation).apply()
                            }
                            PlayerTool(Icons.Default.RecordVoiceOver, "ترجمه گفتار", showLiveSpeechTranslation) {
                                showLiveSpeechTranslation = !showLiveSpeechTranslation
                                prefs.edit().putBoolean("live_speech_translation_enabled", showLiveSpeechTranslation).apply()
                                if (!showLiveSpeechTranslation) liveSpeechSubtitle = ""
                            }
                            PlayerTool(Icons.Default.Translate, "دوبله فارسی", menuDubbingEnabled) {
                                showDubbingDialog = true
                            }
                            PlayerTool(Icons.Default.GridView, "چندنمایی") {
                                player.pause()
                                selected = null
                                page = "چندنمایی"
                            }
                        }
                        if (showSubtitleTranslation) {
                            LiveSubtitleTranslationOverlay(
                                player = player,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (showLiveSpeechTranslation) {
                            LiveAudioTranslationOverlay(
                                modifier = Modifier.fillMaxWidth(),
                                onTranslation = { liveSpeechSubtitle = it }
                            )
                        }
                        if (showPlayerFullscreen) {
                            androidx.compose.ui.window.Dialog(
                                onDismissRequest = { showPlayerFullscreen = false },
                                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                            ) {
                                Box(Modifier.fillMaxSize().background(Color.Black)) {
                                    AndroidView(
                                        factory = { ctx -> PlayerView(ctx).apply {
                                            this.player = player
                                            useController = true
                                            resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                            setKeepContentOnPlayerReset(true)
                                            subtitleView?.visibility = android.view.View.VISIBLE
                                        } },
                                        update = { view ->
                                            if (view.player !== player) view.player = player
                                            view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                            view.subtitleView?.visibility = android.view.View.VISIBLE
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                                        IconButton(
                                            onClick = { playerMenuExpanded = true },
                                            modifier = Modifier.background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(50))
                                        ) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "گزینه‌های پخش", tint = Color.White)
                                        }
                                        DropdownMenu(expanded = playerMenuExpanded, onDismissRequest = { playerMenuExpanded = false }) {
                                            DropdownMenuItem(
                                                text = { Text("کیفیت تصویر") },
                                                leadingIcon = { Icon(Icons.Default.HighQuality, null) },
                                                onClick = {
                                                    qualityChoices = buildList {
                                                        player.currentTracks.groups.forEachIndexed { groupIndex, group ->
                                                            if (group.type == androidx.media3.common.C.TRACK_TYPE_VIDEO) {
                                                                for (trackIndex in 0 until group.length) {
                                                                    if (group.isTrackSupported(trackIndex)) {
                                                                        val format = group.getTrackFormat(trackIndex)
                                                                        val height = format.height
                                                                        val width = format.width
                                                                        val label = if (height > 0) "${height}p" else if (width > 0) "${width}p" else "کیفیت نامشخص"
                                                                        add(VideoQualityChoice(groupIndex, trackIndex, label))
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }.distinctBy { it.label }.sortedByDescending { it.label.removeSuffix("p").toIntOrNull() ?: 0 }
                                                    showQualityDialog = true
                                                    playerMenuExpanded = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("خروج از تمام‌صفحه") },
                                                leadingIcon = { Icon(Icons.Default.FullscreenExit, null) },
                                                onClick = { showPlayerFullscreen = false; playerMenuExpanded = false }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(if (playerLandscape) "چرخش به حالت عمودی" else "چرخش به حالت افقی") },
                                                leadingIcon = { Icon(Icons.Default.ScreenRotation, null) },
                                                onClick = {
                                                    playerLandscape = !playerLandscape
                                                    (context as? MainActivity)?.requestedOrientation =
                                                        if (playerLandscape) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                                    playerMenuExpanded = false
                                                }
                                            )
                                            if (!selected!!.url.contains("iranintl.com", ignoreCase = true)) {
                                                DropdownMenuItem(
                                                    text = { Text(if (recordingActive) "توقف ضبط شبکه" else "شروع ضبط شبکه") },
                                                    leadingIcon = { Icon(if (recordingActive) Icons.Default.Stop else Icons.Default.FiberManualRecord, null) },
                                                    onClick = {
                                                        if (recordingActive) {
                                                            context.stopService(Intent(context, HlsRecorderService::class.java))
                                                            recordingActive = false
                                                        } else {
                                                            val intent = Intent(context, HlsRecorderService::class.java).apply {
                                                                putExtra("name", selected!!.name)
                                                                putExtra("url", selected!!.url)
                                                                putExtra("duration", 360)
                                                            }
                                                            runCatching {
                                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                                                                else context.startService(intent)
                                                                recordingActive = true
                                                            }.onFailure {
                                                                android.widget.Toast.makeText(context, "شروع ضبط ممکن نشد: " + (it.message ?: "خطا"), android.widget.Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                        playerMenuExpanded = false
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("زمان‌بندی ضبط همین شبکه") },
                                                    leadingIcon = { Icon(Icons.Default.CalendarMonth, null) },
                                                    onClick = { showSchedule = true; playerMenuExpanded = false }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("فایل‌های ضبط‌شده") },
                                                leadingIcon = { Icon(Icons.Default.VideoLibrary, null) },
                                                onClick = { page = "ضبط‌ها"; showPlayerFullscreen = false; playerMenuExpanded = false }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("راهنمای زیرنویس و دوبله") },
                                                leadingIcon = { Icon(Icons.Default.HelpOutline, null) },
                                                onClick = { showPlayerHelp = true; playerMenuExpanded = false }
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { showPlayerFullscreen = false },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                                            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(50))
                                    ) {
                                        Icon(Icons.Default.FullscreenExit, contentDescription = "خروج از تمام صفحه", tint = Color.White)
                                    }
                                }
                            }
                        }
                        if (showQualityDialog) {
                            AlertDialog(
                                onDismissRequest = { showQualityDialog = false },
                                title = { Text("انتخاب کیفیت تصویر") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("خودکار (پیشنهادی)", modifier = Modifier.fillMaxWidth().clickable {
                                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                                .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO)
                                                .build()
                                            showQualityDialog = false
                                        }.padding(vertical = 9.dp))
                                        if (qualityChoices.isEmpty()) {
                                            Text("اطلاعات کیفیت این شبکه هنوز دریافت نشده است؛ پس از شروع پخش دوباره امتحان کنید.",
                                                color = SecondaryText)
                                        } else qualityChoices.forEach { choice ->
                                            Text(choice.label, modifier = Modifier.fillMaxWidth().clickable {
                                                val group = player.currentTracks.groups.getOrNull(choice.groupIndex)
                                                if (group != null) {
                                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                                        .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO)
                                                        .addOverride(androidx.media3.common.TrackSelectionOverride(
                                                            group.mediaTrackGroup, listOf(choice.trackIndex)
                                                        )).build()
                                                }
                                                showQualityDialog = false
                                            }.padding(vertical = 9.dp))
                                        }
                                    }
                                },
                                confirmButton = { TextButton(onClick = { showQualityDialog = false }) { Text("بستن") } }
                            )
                        }
                        if (showSubtitleDialog) {
                            AlertDialog(
                                onDismissRequest = { showSubtitleDialog = false },
                                title = { Text("انتخاب زیرنویس") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("خاموش", modifier = Modifier.fillMaxWidth().clickable {
                                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true)
                                                .build()
                                            showSubtitleDialog = false
                                        }.padding(vertical = 8.dp))
                                        if (subtitleChoices.isEmpty()) {
                                            Text("این شبکه در حال حاضر زیرنویس قابل انتخابی ارائه نمی‌کند.", color = SecondaryText)
                                        } else subtitleChoices.forEach { choice ->
                                            Text(choice.label, modifier = Modifier.fillMaxWidth().clickable {
                                                val group = player.currentTracks.groups.getOrNull(choice.groupIndex)
                                                if (group != null) {
                                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                                        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false)
                                                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(
                                                            group.mediaTrackGroup, listOf(choice.trackIndex)
                                                        )).build()
                                                }
                                                showSubtitleDialog = false
                                            }.padding(vertical = 8.dp))
                                        }
                                    }
                                },
                                confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("بستن") } }
                            )
                        }
                        if (showPlayerHelp) {
                            AlertDialog(
                                onDismissRequest = { showPlayerHelp = false },
                                title = { Text("راهنمای زیرنویس و دوبله") },
                                text = {
                                    Column(
                                        modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("۱) انتخاب زیرنویس شبکه", fontWeight = FontWeight.Bold, color = Gold)
                                        Text("از منوی سه‌نقطه گزینه «انتخاب زیرنویس» را بزنید. اگر شبکه زیرنویس متنی ارائه کند، زبان‌های موجود نمایش داده می‌شوند؛ در غیر این صورت گزینه‌ای برای انتخاب وجود ندارد.")
                                        Text("۲) ترجمه زیرنویس", fontWeight = FontWeight.Bold, color = Gold)
                                        Text("برای ترجمه، دکمه «ترجمه زیرنویس شبکه» زیر تصویر پخش را فعال کنید. این قابلیت به وجود زیرنویس متنی قابل‌خواندن در جریان شبکه وابسته است.")
                                        Text("۳) ترجمه گفتار زنده", fontWeight = FontWeight.Bold, color = Gold)
                                        Text("دکمه «ترجمه گفتار زنده» برای دریافت متن گفتار در حال پخش در نظر گرفته شده است. عملکرد آن به اتصال اینترنت، دسترسی سرویس و پشتیبانی نسخه برنامه بستگی دارد.")
                                        Text("۴) تنظیمات دوبله", fontWeight = FontWeight.Bold, color = Gold)
                                        Text("از منوی سه‌نقطه وارد «تنظیمات دوبله» شوید تا گزینه‌های دوبله، زیرنویس هوشمند و زیر و بمی صدا را ببینید. توجه کنید که نمایش تنظیمات به معنی فعال‌بودن کامل دوبله صوتی فارسی در همه شبکه‌ها نیست.")
                                        Text("این راهنما فقط با انتخاب شما باز می‌شود و هنگام تماشای شبکه روی تصویر باقی نمی‌ماند.", color = SecondaryText, fontSize = 12.sp)
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showPlayerHelp = false }) { Text("متوجه شدم") }
                                }
                            )
                        }
                        if (showDubbingDialog) {
                            AlertDialog(
                                onDismissRequest = { showDubbingDialog = false },
                                title = { Text("دوبله فارسی") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("تنظیمات دوبله برای این پخش", color = Gold, fontWeight = FontWeight.Bold)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("فعال‌سازی دوبله", modifier = Modifier.weight(1f))
                                            Switch(checked = menuDubbingEnabled, onCheckedChange = {
                                                menuDubbingEnabled = it
                                                prefs.edit().putBoolean("live_dubbing_enabled", it).apply()
                                            })
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("زیرنویس هوشمند فارسی", modifier = Modifier.weight(1f))
                                            Switch(checked = menuSubtitleEnabled, onCheckedChange = {
                                                menuSubtitleEnabled = it
                                                showSubtitleTranslation = it
                                                prefs.edit().putBoolean("live_subtitle_enabled", it).apply()
                                            })
                                        }
                                        Text("زیر و بمی صدای دوبله")
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf("زیر", "بم").forEach { voiceOption ->
                                                FilterChip(selected = menuDubbingVoice == voiceOption, onClick = {
                                                    menuDubbingVoice = voiceOption
                                                    prefs.edit().putString("live_dubbing_voice", voiceOption).apply()
                                                }, label = { Text(voiceOption) })
                                            }
                                        }
                                        Text("ترجمه زیرنویس فقط وقتی زیرنویس متنی شبکه موجود باشد کار می‌کند. برای ترجمه مستقل از زیرنویس، دکمه «ترجمه گفتار زنده» زیر تصویر پخش را بزنید؛ برنامه صدای خروجی خودش را با اجازه شما دریافت می‌کند.",
                                            color = Color(0xFFFFCC80), fontSize = 11.sp)
                                    }
                                },
                                confirmButton = { TextButton(onClick = { showDubbingDialog = false }) { Text("تمام") } }
                            )
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            OutlinedButton(
                                onClick = { (context as? MainActivity)?.enterPlayerPictureInPicture() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.PictureInPictureAlt, null)
                                Spacer(Modifier.width(8.dp))
                                Text("پخش شناور (تصویر در تصویر)")
                            }
                        }
                    } else {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.OpenInNew, null, tint = Gold)
                                Spacer(Modifier.width(10.dp))
                                Text("پخش در برنامه خارجی انتخاب‌شده از فهرست اندروید", color = TextMain, fontSize = 12.sp)
                            }
                        }
                    }
                    LaunchedEffect(selectedPlaybackUrl, selected!!.httpHeaders, useExternalPlayer, selected!!.kind) {
                        val streamAddress = selectedPlaybackUrl ?: selected!!.url
                        // Radio is audio-first: disable video tracks even if a broadcaster
                        // publishes an audio+video HLS feed. TV playback restores video.
                        trackSelector.setParameters(
                            trackSelector.buildUponParameters()
                                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, selected!!.kind == "رادیو")
                                .build()
                        )
                        // Use music audio-focus semantics for radio streams, movie semantics for TV.
                        player.setAudioAttributes(
                            androidx.media3.common.AudioAttributes.Builder()
                                .setUsage(C.USAGE_MEDIA)
                                .setContentType(if (selected!!.kind == "رادیو") C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
                                .build(),
                            true
                        )
                        val officialWebPage = streamAddress.contains("ott.iranintl.com", ignoreCase = true) ||
                            streamAddress.contains("iranintl.com/live", ignoreCase = true)
                        if (selected!!.kind == "وب") {
                            player.pause()
                        } else if (officialWebPage) {
                            player.pause()
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(streamAddress))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure {
                                android.widget.Toast.makeText(context, "صفحه رسمی پخش ایران اینترنشنال باز نشد.", android.widget.Toast.LENGTH_LONG).show()
                            }
                        } else if (useExternalPlayer) {
                            player.pause()
                            runCatching {
                                val mimeType = if (selected!!.kind == "رادیو") "audio/*" else "application/vnd.apple.mpegurl"
                                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(streamAddress), mimeType)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(Intent.createChooser(viewIntent, "انتخاب پخش‌کننده خارجی"))
                            }.onFailure {
                                android.widget.Toast.makeText(context, "پخش‌کننده سازگار پیدا نشد؛ پخش‌کننده داخلی را انتخاب کنید.", android.widget.Toast.LENGTH_LONG).show()
                                useExternalPlayer = false
                            }
                        } else {
                            // IranSeda national and provincial radio endpoints are HLS.
                            // Declare HLS explicitly so Media3 treats every station identically,
                            // even when the broadcaster returns a URL without a .m3u8 suffix.
                            val isIranSedaRadioHls = selected!!.kind == "رادیو" &&
                                (selected!!.groupTitle.contains("شبکه‌های سراسری") ||
                                 selected!!.groupTitle.contains("شبکه‌های استانی") ||
                                 selected!!.groupTitle.contains("شبکه های سراسری") ||
                                 selected!!.groupTitle.contains("شبکه های استانی") ||
                                 streamAddress.substringBefore("?").endsWith(".m3u8", ignoreCase = true))
                            val mediaItem = if (isIranSedaRadioHls) {
                                MediaItem.Builder()
                                    .setUri(streamAddress)
                                    .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                                    .build()
                            } else MediaItem.fromUri(streamAddress)
                            player.setMediaItem(mediaItem)
                            player.prepare()
                            player.playWhenReady = true
                        }
                    }
                    Text("در صورت پشتیبانی منبع، پخش زنده در این قسمت نمایش داده می‌شود.", color = SecondaryText, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    if ((selectedPlaybackUrl ?: selected!!.url).contains("iranintl.com", ignoreCase = true)) {
                        Text("پخش ایران اینترنشنال از صفحه رسمی شبکه باز می‌شود؛ ضبط مستقیم این صفحه در برنامه فعال نیست.",
                            color = SecondaryText, fontSize = 12.sp)
                    }
                } else when (page) {
                    "افزودن منابع" -> AddSourcesPage(
                        selectedM3uName = selectedM3uName,
                        onAdd = { c -> channels.add(c); saveChannels(); page = "خانه" },
                        onImport = { m3uLauncher.launch(arrayOf("*/*")) }
                    )
                    "بیشتر" -> MorePage(
                        onSchedule = { page = "زمان‌بندی‌ها" },
                        onAbout = { page = "درباره ما" },
                        onSources = { page = "افزودن منابع" },
                        onRecordings = { page = "ضبط‌ها" },
                        onLiveDubbing = { page = "دوبله هوشمند زنده" },
                        onSettings = { page = "تنظیمات" },
                        onBackupExport = { backupExportLauncher.launch("SALAR-TV-Backup.json") },
                        onBackupImport = { backupImportLauncher.launch(arrayOf("application/json", "text/json", "*/*")) },
                        onPilgrimage = { page = "زیارت آنلاین" },
                    )
                    "چندنمایی" -> MultiViewPage(
                        channels = channels.filter { it.kind == "تلویزیون" && it.url !in lockedChannelUrls },
                        themeMode = themeMode
                    )
                    "زیارت آنلاین" -> PilgrimagePage(
                        savedChannels = channels,
                        onPlay = { selectChannel(it) },
                        onAdd = { channel -> channels.add(channel); saveChannels() }
                    )
                    "دوبله هوشمند زنده" -> LiveDubbingPage()
                    "تنظیمات" -> SettingsPage(
                        weakInternetMode = weakInternetMode,
                        onWeakInternetModeChange = { enabled ->
                            weakInternetMode = enabled
                            prefs.edit().putBoolean("weak_internet_mode", enabled).apply()
                        },
                        appLanguage = appLanguage,
                        onAppLanguageChange = { code ->
                            appLanguage = code
                            prefs.edit().putString("app_language", code).apply()
                        },
                        themeMode = themeMode,
                        onThemeModeChange = { mode ->
                            themeMode = mode
                            prefs.edit().putString("theme_mode", mode).apply()
                        },
                        onChildLock = { page = "قفل کودک" },
                        fontScale = appFontScale,
                        onFontScaleChange = { scale ->
                            appFontScale = scale.coerceIn(0.85f, 1.3f)
                            prefs.edit().putFloat("font_scale", appFontScale).apply()
                        }
                    )
                    "قفل کودک" -> ChildLockPage(
                        channels = channels.distinctBy { it.url },
                        lockedUrls = lockedChannelUrls.toSet(),
                        currentPinHash = childPinHash,
                        onBack = { page = "تنظیمات" },
                        onToggle = { channel, locked, enteredPin ->
                            if (hashChildPin(enteredPin) == childPinHash) {
                                if (locked && channel.url !in lockedChannelUrls) lockedChannelUrls.add(channel.url)
                                else if (!locked) lockedChannelUrls.remove(channel.url)
                                saveLockedChannels()
                                true
                            } else false
                        },
                        onSavePin = { oldPin, newPin ->
                            val oldMatches = childPinHash.isBlank() || hashChildPin(oldPin) == childPinHash
                            if (oldMatches && newPin.length in 4..8 && newPin.all(Char::isDigit)) {
                                childPinHash = hashChildPin(newPin)
                                prefs.edit().putString("child_lock_pin_hash", childPinHash).apply()
                                true
                            } else false
                        }
                    )
                    "زمان‌بندی‌ها" -> ScheduledRecordingsPage(
                        items = scheduledRecordings.toList(),
                        onAdd = { showSchedule = true },
                        onCancel = { item ->
                            val alarm = context.getSystemService(AlarmManager::class.java)
                            val pending = PendingIntent.getBroadcast(context, item.requestCode,
                                Intent(context, RecordingAlarmReceiver::class.java),
                                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                            if (pending != null) {
                                alarm.cancel(pending)
                                pending.cancel()
                            }
                            scheduledRecordings.removeAll { it.requestCode == item.requestCode }
                            saveScheduledRecordings()
                        }
                    )
                    "ضبط‌ها" -> RecordingsPage(
                        files = (context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
                            ?: context.filesDir).listFiles()?.filter { it.isFile && it.extension.lowercase() in setOf("ts", "mp4", "m4v", "mkv", "mp3", "aac", "ogg", "wav", "m4a", "audio") }
                            ?.sortedByDescending { it.lastModified() } ?: emptyList(),
                        onPlay = { file ->
                            useExternalPlayer = false
                            selected = Channel(file.nameWithoutExtension, Uri.fromFile(file).toString(), "ضبط‌شده", "تلویزیون")
                        },
                        onDelete = { file -> file.delete(); page = "ضبط‌ها" }
                    )
                    "درباره ما" -> AboutPage()
                    "تلویزیون" -> TvCountryPage(
                        onCountry = { country -> page = if (country == "عربی") "شبکه‌های عربی" else "کشور:$country" },
                        onMultiView = { page = "چندنمایی" }
                    )
                    "شبکه‌های عربی" -> ArabicCountriesPage(channels = channels, onCountry = { country -> page = "عربی:$country" })
                    "کشور:سایر" -> WorldChannelsPage(channels = channels, onGroup = { group -> page = "جهان:$group" })
                    "کشورهای منتخب" -> TvCountryPage(onCountry = { country -> page = "کشور:$country" })
                    "کشور:ایران" -> IranTvPage(
                        channels = channels,
                        onSelect = { selectChannel(it) },
                        onFavorite = { c -> toggleFavorite(channels, c, ::saveChannels) },
                        onEdit = { editingChannel = it },
                        onDelete = { c -> channels.removeAll { it.url == c.url }; saveChannels() },
                        onRefresh = { refreshChannels("تلویزیون") },
                        isRefreshing = isRefreshingChannels,
                        lastRefresh = lastChannelRefresh,
                        section = iranTvSection,
                        onSectionChange = { iranTvSection = it },
                        onMultiView = { page = "چندنمایی" }
                    )
                    page.takeIf { it.startsWith("کشور:") } -> {
                        val country = page.removePrefix("کشور:")
                        val arabicCountries = setOf("عربستان", "امارات", "قطر", "کویت", "بحرین", "عمان", "عراق", "اردن", "لبنان", "سوریه", "فلسطین", "مصر", "مراکش", "الجزایر", "تونس", "لیبی", "یمن", "سودان")
                        val filtered = channels.filter { c ->
                            c.kind == "تلویزیون" && when (country) {
                                "ایران" -> c.country == "ایران"
                                "ترکیه" -> c.country == "ترکیه"
                                "آذربایجان" -> c.country == "آذربایجان" || c.country == "جمهوری آذربایجان"
                                "اسرائیل" -> c.country == "اسرائیل"
                                "سایر" -> c.country == "سایر" || c.country == "خارج از ایران" ||
                                    c.country == "فارسی‌زبان خارج از ایران" ||
                                    (c.country !in setOf("ایران", "ترکیه", "آذربایجان", "جمهوری آذربایجان", "اسرائیل") && c.country !in arabicCountries)
                                else -> c.country == country
                            }
                        }
                        ChannelList(filtered, onSelect = { selectChannel(it) },
                            onFavorite = { c -> toggleFavorite(channels, c, ::saveChannels) },
                            onEdit = { editingChannel = it }, onDelete = { c -> channels.removeAll { it.url == c.url }; saveChannels() },
                            onRefresh = { refreshChannels("تلویزیون") }, isRefreshing = isRefreshingChannels, lastRefresh = lastChannelRefresh)
                    }
                    "رادیو" -> RadioChannelsPage(
                        channels = channels.filter { it.kind == "رادیو" },
                        onSelect = { selectChannel(it) },
                        onFavorite = { c -> toggleFavorite(channels, c, ::saveChannels) },
                        onEdit = { editingChannel = it },
                        onDelete = { c -> channels.removeAll { it.url == c.url }; saveChannels() },
                        onRefresh = { refreshChannels("رادیو") },
                        isRefreshing = isRefreshingChannels,
                        lastRefresh = lastChannelRefresh,
                        backgroundRadioEnabled = backgroundRadioEnabled,
                        onBackgroundRadioEnabledChange = { enabled ->
                            backgroundRadioEnabled = enabled
                            prefs.edit().putBoolean("background_radio_enabled", enabled).apply()
                        },
                        onMove = { from, to ->
                            val fromIndex = channels.indexOfFirst { it.url == from.url }
                            val toIndex = channels.indexOfFirst { it.url == to.url }
                            if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
                                val moved = channels.removeAt(fromIndex)
                                channels.add(toIndex, moved)
                                saveChannels()
                            }
                        }
                    )
                    "علاقه‌مندی‌ها" -> ChannelList(channels.filter { it.favorite }, onSelect = { selectChannel(it) },
                        onFavorite = { c -> toggleFavorite(channels, c, ::saveChannels) },
                        onEdit = { editingChannel = it }, onDelete = { c -> channels.removeAll { it.url == c.url }; saveChannels() })
                    else -> if (page.startsWith("عربی:") || page.startsWith("جهان:")) {
                        val group = if (page.startsWith("عربی:")) page.removePrefix("عربی:") else page.removePrefix("جهان:")
                        ChannelList(channels.filter { it.kind == "تلویزیون" && it.country == group },
                            onSelect = { selectChannel(it) },
                            onFavorite = { c -> toggleFavorite(channels, c, ::saveChannels) },
                            onEdit = { editingChannel = it },
                            onDelete = { c -> channels.removeAll { it.url == c.url }; saveChannels() })
                    } else HomePage(channels, onSelect = { selectChannel(it) }, onAdd = { page = "افزودن منابع" },
                        onEdit = { editingChannel = it }, onDelete = { c -> channels.removeAll { it.url == c.url }; saveChannels() },
                        onPage = { destination -> page = destination },
                        dynamicCountries = (listOf("ایران", "ترکیه", "آذربایجان", "اسرائیل", "عربی", "سایر") + selectedDynamicCountries)
                            .distinct().map { name ->
                                name to when (name) {
                                    "ایران" -> "🇮🇷"
                                    "ترکیه" -> "🇹🇷"
                                    "آذربایجان", "جمهوری آذربایجان" -> "🇦🇿"
                                    "اسرائیل" -> "🇮🇱"
                                    "عربی" -> "🌍"
                                    else -> "🌐"
                                }
                            },
                        onDynamicCountry = { country -> page = "کشور:$country" },
                        onMoreDynamicCountries = { page = "کشورهای منتخب" })
                }
            }
        }
    }
    }

    if (showChildPinDialog) {
        AlertDialog(
            onDismissRequest = { showChildPinDialog = false; pendingLockedChannel = null },
            title = { Text("قفل کودک", color = Gold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("برای پخش «${pendingLockedChannel?.name ?: "این شبکه"}» رمز والد را وارد کنید.")
                    OutlinedTextField(
                        value = childPinEntry,
                        onValueChange = { childPinEntry = it.filter(Char::isDigit).take(8); childPinError = "" },
                        label = { Text("رمز والد") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                    )
                    if (childPinError.isNotBlank()) Text(childPinError, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (hashChildPin(childPinEntry) == childPinHash && childPinEntry.isNotBlank()) {
                        pageBeforePlayer = page
                        selected = pendingLockedChannel
                        showChildPinDialog = false
                        pendingLockedChannel = null
                        childPinEntry = ""
                    } else childPinError = "رمز واردشده صحیح نیست."
                }) { Text("تأیید و پخش", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { showChildPinDialog = false; pendingLockedChannel = null }) { Text("انصراف") } }
        )
    }

    if (editingChannel != null) {
        val original = editingChannel!!
        var name by remember(original.url) { mutableStateOf(original.name) }
        var url by remember(original.url) { mutableStateOf(original.url) }
        var backupUrl by remember(original.url) { mutableStateOf(original.backupUrl) }
        var preferredSource by remember(original.url) { mutableIntStateOf(original.preferredSource.coerceIn(0, 1)) }
        var country by remember(original.url) { mutableStateOf(original.country) }
        var kind by remember(original.url) { mutableStateOf(original.kind) }
        AlertDialog(
            onDismissRequest = { editingChannel = null },
            title = { Text("ویرایش شبکه", color = Gold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("نام شبکه") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("سرور اول / لینک اصلی") }, singleLine = true)
                    OutlinedTextField(backupUrl, { backupUrl = it }, label = { Text("سرور دوم / لینک جایگزین (اختیاری)") }, placeholder = { Text("https://...") }, singleLine = true)
                    if (backupUrl.isNotBlank()) {
                        Text("منبع فعال برای پخش", color = Gold, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = preferredSource == 0, onClick = { preferredSource = 0 }, label = { Text("سرور اول") })
                            FilterChip(selected = preferredSource == 1, onClick = { preferredSource = 1 }, label = { Text("سرور دوم") })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("ایران", "ترکیه", "آذربایجان", "سایر").forEach {
                            FilterChip(selected = country == it, onClick = { country = it }, label = { Text(it) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("تلویزیون", "رادیو").forEach {
                            FilterChip(selected = kind == it, onClick = { kind = it }, label = { Text(it) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank() &&
                        (url.startsWith("http://") || url.startsWith("https://")) &&
                        (backupUrl.isBlank() || backupUrl.startsWith("http://") || backupUrl.startsWith("https://"))) {
                        val index = channels.indexOfFirst { it.url == original.url }
                        if (index >= 0) {
                            val updated = original.copy(
                                name = name.trim(), url = url.trim(),
                                backupUrl = backupUrl.trim(),
                                preferredSource = if (backupUrl.isBlank()) 0 else preferredSource,
                                country = country, kind = kind
                            )
                            channels[index] = updated
                            if (selected?.url == original.url) selected = updated
                        }
                        saveChannels()
                        editingChannel = null
                    }
                }) { Text("ذخیره تغییرات", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { editingChannel = null }) { Text("انصراف") } }
        )
    }

    if (showSchedule) {
        var title by remember { mutableStateOf(selected?.name ?: "") }
        var streamUrl by remember { mutableStateOf(selectedPlaybackUrl ?: selected?.url ?: "") }
        var dateTime by remember { mutableStateOf("") }
        var duration by remember { mutableStateOf("60") }
        var scheduleError by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSchedule = false },
            title = { Text("زمان‌بندی ضبط", color = Gold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("نام شبکه یا برنامه")
                    OutlinedTextField(title, { title = it }, placeholder = { Text("مثلاً خبر") })
                    OutlinedTextField(streamUrl, { streamUrl = it }, label = { Text("لینک پخش مستقیم یا HLS / M3U8") },
                        placeholder = { Text("https://server/live/index.m3u8") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Text("زمان شروع (نمونه: 2026-12-01 20:30)")
                    OutlinedTextField(dateTime, { dateTime = it }, placeholder = { Text("YYYY-MM-DD HH:mm") }, singleLine = true)
                    OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(3) },
                        label = { Text("مدت ضبط به دقیقه (۱ تا ۳۶۰)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    if (scheduleError.isNotBlank()) Text(scheduleError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    Text("ضبط شبکه‌های HLS و رادیوهای دارای جریان مستقیم HTTP/HTTPS پشتیبانی می‌شود؛ اتصال اینترنت پایدار لازم است.",
                        color = MutedText, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        val start = LocalDateTime.parse(dateTime.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                        val startMillis = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        val minutes = duration.toIntOrNull()?.coerceIn(1, 360) ?: error("مدت ضبط را بین ۱ تا ۳۶۰ دقیقه وارد کنید.")
                        require(title.isNotBlank()) { "نام برنامه را وارد کنید." }
                        require(streamUrl.trim().startsWith("https://") || streamUrl.trim().startsWith("http://")) { "لینک معتبر HTTP یا HTTPS وارد کنید." }
                        require(startMillis > System.currentTimeMillis()) { "زمان شروع باید در آینده باشد." }
                        val requestCode = (title + streamUrl + startMillis).hashCode()
                        val newItem = ScheduledRecording(title.trim(), streamUrl.trim(), startMillis, minutes)
                        require(scheduledRecordings.none { it.requestCode == newItem.requestCode }) {
                            "این ضبط قبلاً زمان‌بندی شده است."
                        }
                        val alarmIntent = Intent(context, RecordingAlarmReceiver::class.java).apply {
                            putExtra("name", title.trim())
                            putExtra("url", streamUrl.trim())
                            putExtra("duration", minutes)
                        }
                        val pending = PendingIntent.getBroadcast(context, requestCode, alarmIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                        val alarm = context.getSystemService(AlarmManager::class.java)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
                            context.startActivity(Intent(
                                android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            scheduleError = "برای اجرای دقیق ضبط خودکار، مجوز «هشدارها و یادآوری‌ها» را فعال کنید؛ سپس دوباره ذخیره را بزنید."
                            return@TextButton
                        }
                        alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, startMillis, pending)
                        scheduledRecordings.add(newItem)
                        saveScheduledRecordings()
                        schedules = (schedules + "\n$title | $dateTime | $minutes دقیقه").trim()
                        prefs.edit().putString("schedules", schedules).apply()
                        showSchedule = false
                    } catch (e: Exception) {
                        scheduleError = e.message ?: "اطلاعات زمان‌بندی معتبر نیست."
                    }
                }) { Text("ذخیره", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { showSchedule = false }) { Text("انصراف") } }
        )
    }
}

@Composable
fun ScheduledRecordingsPage(items: List<ScheduledRecording>, onAdd: () -> Unit, onCancel: (ScheduledRecording) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("ضبط‌های زمان‌بندی‌شده", color = Gold, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = Gold)) {
                Icon(Icons.Default.Add, contentDescription = null, tint = Color.Black)
                Text("افزودن", color = Color.Black)
            }
        }
        if (items.isEmpty()) Text("هنوز ضبطی زمان‌بندی نشده است.", color = SecondaryText)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.requestCode }) { item ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.name, color = TextMain, fontWeight = FontWeight.Bold)
                        Text(java.text.SimpleDateFormat("yyyy/MM/dd  HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(item.startMillis)) + "  •  " + item.durationMinutes + " دقیقه",
                            color = SecondaryText, fontSize = 12.sp)
                        Text(item.url, color = MutedText, fontSize = 10.sp, maxLines = 1)
                        TextButton(onClick = { onCancel(item) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text("لغو زمان‌بندی", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HomePage(channels: List<Channel>, onSelect: (Channel) -> Unit, onAdd: () -> Unit,
             onEdit: (Channel) -> Unit = {}, onDelete: (Channel) -> Unit = {},
             onPage: (String) -> Unit = {},
             dynamicCountries: List<Pair<String, String>> = emptyList(),
             onDynamicCountry: (String) -> Unit = {},
             onMoreDynamicCountries: () -> Unit = {}) {
    val tvCount = channels.count { it.kind == "تلویزیون" }
    val radioCount = channels.count { it.kind == "رادیو" }
    val countries = dynamicCountries.distinctBy { it.first }
    val gold = Gold
    val neonBlue = Gold
    val quick = listOf(
        Triple("تلویزیون", "پخش زنده شبکه‌ها", Icons.Default.LiveTv),
        Triple("رادیو", "ایستگاه‌های رادیویی", Icons.Default.Radio),
        Triple("شبکه‌های خارجی", "کشورهای جهان", Icons.Default.Public),
        Triple("زمان‌بندی‌ها", "ضبط خودکار برنامه", Icons.Default.CalendarMonth),
        Triple("زیارت آنلاین", "پخش حرم‌های مطهر", Icons.Default.AccountBalance),
        Triple("افزودن منابع", "لینک و فهرست M3U", Icons.Default.AddCircle),
        Triple("تنظیمات", "شخصی‌سازی برنامه", Icons.Default.Settings),
        Triple("علاقه‌مندی‌ها", "شبکه‌های منتخب", Icons.Default.Favorite)
    )
    val accents = listOf(Color(0xFF18A7FF), Color(0xFFFFC247), Color(0xFF5D8CFF), Color(0xFFFF9C3D),
        Color(0xFFFFC247), Color(0xFF28C9E8), Color(0xFF9BA9C5), Color(0xFFFF6E9A))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(
                androidx.compose.ui.graphics.Brush.linearGradient(listOf(Gold.copy(alpha = .98f), Gold.copy(alpha = .42f), Background)),
                RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.LiveTv, null, tint = Background, modifier = Modifier.size(35.dp))
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("SALAR ", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("TV", color = gold, fontSize = 24.sp, fontWeight = FontWeight.Black)
                }
                Text("تلویزیون، رادیو و سرگرمی آنلاین", color = SecondaryText, fontSize = 11.sp)
            }
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF101F36),
                border = androidx.compose.foundation.BorderStroke(1.dp, gold.copy(alpha = 0.65f))) {
                IconButton(onClick = onAdd) { Icon(Icons.Default.AddLink, "افزودن منبع", tint = gold) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("$tvCount شبکه تلویزیونی" to Icons.Default.Tv, "$radioCount ایستگاه رادیویی" to Icons.Default.Radio).forEach { item ->
                Surface(Modifier.weight(1f), color = Panel, shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Gold.copy(alpha = .52f))) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(item.second, null, tint = gold, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(item.first, color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("دسترسی سریع", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Text("۸ بخش اصلی", color = gold, fontSize = 10.sp)
        }
        quick.chunked(2).forEachIndexed { rowIndex, rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                rowItems.forEachIndexed { index, item ->
                    val itemIndex = rowIndex * 2 + index
                    val accent = accents[itemIndex]
                    Card(Modifier.weight(1f).height(124.dp).clickable { onPage(if (item.first == "شبکه‌های خارجی") "تلویزیون" else item.first) },
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Panel),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, accent.copy(alpha = .92f))) {
                        Box(Modifier.fillMaxSize().background(
                            androidx.compose.ui.graphics.Brush.linearGradient(listOf(accent.copy(alpha = .26f), Panel, Background)))) {
                            Box(Modifier.align(Alignment.TopEnd).size(88.dp).background(
                                androidx.compose.ui.graphics.Brush.radialGradient(listOf(accent.copy(alpha = .28f), Color.Transparent)),
                                RoundedCornerShape(bottomStart = 88.dp)))
                            Box(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter).background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = .95f), Color.Transparent))))
                            Column(Modifier.fillMaxSize().padding(11.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween) {
                                Box(Modifier.size(52.dp).background(
                                    androidx.compose.ui.graphics.Brush.radialGradient(listOf(accent.copy(alpha = .42f), Color(0xFF10223D))),
                                    RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                                    Icon(item.third, null, tint = accent, modifier = Modifier.size(34.dp))
                                }
                                Text(item.first, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                Text(item.second, color = SecondaryText, fontSize = 9.sp, maxLines = 1)
                            }
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("انتخاب کشور", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Text("برای دیدن همه، افقی بکشید  ↔", color = gold, fontSize = 10.sp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            countries.forEachIndexed { index, pair ->
                val (name, flag) = pair
                val accent = when(name) {
                    "ایران" -> Color(0xFF31D69A)
                    "ترکیه" -> Color(0xFFFF6375)
                    "آذربایجان", "جمهوری آذربایجان" -> Color(0xFF35C9F4)
                    "اسرائیل" -> Color(0xFF77A9FF)
                    else -> accents[index % accents.size]
                }
                Card(Modifier.width(116.dp).height(130.dp).clickable { onDynamicCountry(name) },
                    shape = RoundedCornerShape(21.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, accent)) {
                    Box(Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(accent.copy(alpha = .28f), Panel, Background)))) {
                        Column(Modifier.fillMaxSize().padding(9.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceEvenly) {
                            CountryArtwork(name = name, accent = accent, compact = true)
                            Text(name, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            Text("مشاهده شبکه‌ها  ›", color = accent, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("شبکه‌های منتخب", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("مشاهده تلویزیون  ←", color = gold, fontSize = 10.sp, modifier = Modifier.clickable { onPage("تلویزیون") })
        }
        val featured = channels.filter { it.kind == "تلویزیون" && it.logoUrl.isNotBlank() }.take(8)
        if (featured.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                featured.forEach { channel ->
                    Card(Modifier.width(94.dp).clickable { onSelect(channel) }, shape = RoundedCornerShape(15.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF101D32)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1C75C9))) {
                        Column(Modifier.fillMaxWidth().padding(9.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            ChannelLogo(channel.logoUrl, channel.kind)
                            Text(channel.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CountryArtwork(name: String, accent: Color, compact: Boolean = false) {
    val emblem = when (name) {
        "ایران" -> "🏛️"
        "ترکیه" -> "🕌"
        "آذربایجان", "جمهوری آذربایجان" -> "🔥"
        "عربی" -> "🌙"
        "اسرائیل" -> "🏙️"
        else -> "🌐"
    }
    val landmark = when (name) {
        "ایران" -> "برج آزادی"
        "ترکیه" -> "ایاصوفیه"
        "آذربایجان", "جمهوری آذربایجان" -> "برج‌های شعله"
        else -> "شبکه‌های جهانی"
    }
    val flagColors = when (name) {
        "ایران" -> listOf(Color(0xFF239B56), Color.White, Color(0xFFDA3A3A))
        "ترکیه" -> listOf(Color(0xFFE32636), Color(0xFFE32636), Color(0xFFE32636))
        "آذربایجان", "جمهوری آذربایجان" -> listOf(Color(0xFF20A7E8), Color(0xFFE84155), Color(0xFF36A66A))
        else -> listOf(accent, Color(0xFF182A48), accent)
    }
    val artworkHeight = if (compact) 58.dp else 82.dp
    Box(
        Modifier.fillMaxWidth().height(artworkHeight)
            .background(Panel, RoundedCornerShape(13.dp))
            .border(1.dp, accent.copy(alpha = .65f), RoundedCornerShape(13.dp))
            .clip(RoundedCornerShape(13.dp))
    ) {
        Column(Modifier.fillMaxSize()) {
            flagColors.forEach { color -> Box(Modifier.fillMaxWidth().weight(1f).background(color.copy(alpha = .72f))) }
        }
        Box(Modifier.fillMaxSize().background(
            androidx.compose.ui.graphics.Brush.horizontalGradient(
                listOf(Color(0xFF061225).copy(alpha = .08f), Color(0xFF061225).copy(alpha = .82f))
            )
        ))
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(emblem, fontSize = if (compact) 29.sp else 43.sp)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                if (name == "ترکیه") Text("☾ ★", color = Color.White, fontSize = if (compact) 12.sp else 16.sp,
                    fontWeight = FontWeight.Black)
                if (name == "آذربایجان" || name == "جمهوری آذربایجان") Text("☾ ★", color = Color.White,
                    fontSize = if (compact) 12.sp else 16.sp, fontWeight = FontWeight.Black)
                Text(landmark, color = Color.White, fontSize = if (compact) 8.sp else 11.sp,
                    fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
    }
}

@Composable
fun TvCountryPage(onCountry: (String) -> Unit, onMultiView: () -> Unit = {}) {
    data class CountryCard(val name: String, val color: Color, val subtitle: String)
    val countries = listOf(
        CountryCard("ایران", Color(0xFF36D69A), "شبکه‌های سراسری و استانی"),
        CountryCard("ترکیه", Color(0xFFFF6578), "شبکه‌های ملی و خصوصی"),
        CountryCard("آذربایجان", Color(0xFF36C9F1), "شبکه‌های جمهوری آذربایجان"),
        CountryCard("اسرائیل", Color(0xFF78A9FF), "شبکه‌های داخلی و بین‌المللی"),
        CountryCard("عربی", Color(0xFFFFB84A), "شبکه‌های کشورهای عربی"),
        CountryCard("سایر", Color(0xFFB69AFF), "دیگر شبکه‌های جهان")
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("شبکه‌های تلویزیونی", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("کشور و منطقهٔ موردنظر را انتخاب کنید", color = Color(0xFFB8C8E0), fontSize = 12.sp)
        Button(onClick = onMultiView, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Background),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Default.GridView, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("چندنمایی هم‌زمان شبکه‌ها")
        }
        countries.chunked(2).forEach { rowCountries ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                rowCountries.forEach { country ->
                    Card(Modifier.weight(1f).height(174.dp).clickable { onCountry(country.name) },
                        shape = RoundedCornerShape(21.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF09182E)),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, country.color)) {
                        Box(Modifier.fillMaxSize().background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(country.color.copy(alpha = .28f),
                                Color(0xFF102342), Color(0xFF070F20))))) {
                            Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly) {
                                CountryArtwork(country.name, country.color)
                                Text(country.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                Text(country.subtitle, color = country.color, fontSize = 9.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun ArabicCountriesPage(channels: List<Channel>, onCountry: (String) -> Unit) {
    data class ArabicCountry(val name: String, val flag: String, val accent: Color)
    val countries = listOf(
        ArabicCountry("عربستان", "🇸🇦", Color(0xFF45D483)),
        ArabicCountry("امارات", "🇦🇪", Color(0xFF39C9E8)),
        ArabicCountry("قطر", "🇶🇦", Color(0xFFB58BDB)),
        ArabicCountry("کویت", "🇰🇼", Color(0xFF67A9FF)),
        ArabicCountry("بحرین", "🇧🇭", Color(0xFFFFB45E)),
        ArabicCountry("عمان", "🇴🇲", Color(0xFF45C9A1)),
        ArabicCountry("عراق", "🇮🇶", Color(0xFFE5B84D)),
        ArabicCountry("اردن", "🇯🇴", Color(0xFFE77C75)),
        ArabicCountry("لبنان", "🇱🇧", Color(0xFF68C9B0)),
        ArabicCountry("سوریه", "🇸🇾", Color(0xFFD58A62)),
        ArabicCountry("فلسطین", "🇵🇸", Color(0xFF6BCB8C)),
        ArabicCountry("مصر", "🇪🇬", Color(0xFFE0B45D)),
        ArabicCountry("مراکش", "🇲🇦", Color(0xFFDB7777)),
        ArabicCountry("الجزایر", "🇩🇿", Color(0xFF75B98A)),
        ArabicCountry("تونس", "🇹🇳", Color(0xFFE06D75)),
        ArabicCountry("لیبی", "🇱🇾", Color(0xFF79A9D9)),
        ArabicCountry("یمن", "🇾🇪", Color(0xFFCE9B65)),
        ArabicCountry("سودان", "🇸🇩", Color(0xFFB28BD6))
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("شبکه‌های کشورهای عربی", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("کشور را انتخاب کنید تا شبکه‌های همان کشور نمایش داده شوند",
            color = Color(0xFFB8C8E0), fontSize = 12.sp)
        countries.chunked(2).forEach { rowCountries ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                rowCountries.forEach { country ->
                    val count = channels.count { it.kind == "تلویزیون" && it.country == country.name }
                    Card(Modifier.weight(1f).height(132.dp).clickable { onCountry(country.name) },
                        shape = RoundedCornerShape(19.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF09182E)),
                        border = androidx.compose.foundation.BorderStroke(1.4.dp, country.accent)) {
                        Box(Modifier.fillMaxSize().background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(country.accent.copy(alpha = .25f), Color(0xFF102342), Color(0xFF070F20))))) {
                            Column(Modifier.fillMaxSize().padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly) {
                                Text(country.flag, fontSize = 30.sp)
                                Text(country.name, color = Color.White, fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold)
                                Text("$count شبکه", color = country.accent, fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (rowCountries.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}


@Composable
fun WorldChannelsPage(channels: List<Channel>, onGroup: (String) -> Unit) {
    data class WorldGroup(val name: String, val flag: String, val accent: Color)
    val groups = listOf(
        WorldGroup("روسیه", "🇷🇺", Color(0xFF6EA8FF)),
        WorldGroup("آمریکا", "🇺🇸", Color(0xFFE77B85)),
        WorldGroup("فرانسه", "🇫🇷", Color(0xFF7A9DFF)),
        WorldGroup("آلمان", "🇩🇪", Color(0xFFFFBD65)),
        WorldGroup("زبان کردی", "🟩", Color(0xFF55C99A)),
        WorldGroup("زبان روسی", "🟥", Color(0xFF7AA7F5)),
        WorldGroup("زبان فرانسوی", "🟦", Color(0xFF72A9E8)),
        WorldGroup("زبان آلمانی", "⬛", Color(0xFFE2B45F)),
        WorldGroup("زبان انگلیسی", "🌐", Color(0xFFB28BDE))
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("شبکه‌های جهان", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("انتخاب کشور یا زبان؛ فهرست‌ها با لینک‌های پخش تلویزیونی بارگذاری می‌شوند",
            color = Color(0xFFB8C8E0), fontSize = 11.sp)
        groups.chunked(2).forEach { rowGroups ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                rowGroups.forEach { group ->
                    val count = channels.count { it.kind == "تلویزیون" && it.country == group.name }
                    Card(Modifier.weight(1f).height(125.dp).clickable { onGroup(group.name) },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF09182E)),
                        border = androidx.compose.foundation.BorderStroke(1.4.dp, group.accent)) {
                        Box(Modifier.fillMaxSize().background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(group.accent.copy(alpha = .24f), Color(0xFF102342), Color(0xFF070F20))))) {
                            Column(Modifier.fillMaxSize().padding(9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly) {
                                Text(group.flag, fontSize = 28.sp)
                                Text(group.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                Text("$count شبکه", color = group.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (rowGroups.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun IranTvPage(channels: List<Channel>, onSelect: (Channel) -> Unit, onFavorite: (Channel) -> Unit,
               onEdit: (Channel) -> Unit, onDelete: (Channel) -> Unit,
               onRefresh: () -> Unit, isRefreshing: Boolean, lastRefresh: String,
               section: String, onSectionChange: (String) -> Unit,
               onMultiView: () -> Unit = {}) {
    val iran = channels.filter { it.kind == "تلویزیون" && it.country == "ایران" }
    fun isNational(c: Channel) = categoryForChannel(c) == "شبکه‌های سراسری"
    fun isProvincial(c: Channel) = categoryForChannel(c) == "شبکه‌های استانی"
    fun isSatellite(c: Channel): Boolean {
        val v = (c.name + " " + c.groupTitle).lowercase()
        return listOf("ماهواره", "satellite", "persiana", "gem ", "manoto", "ایران اینترنشنال",
            "من و تو", "بی‌بی‌سی فارسی", "bbc persian", "voa").any { it in v } ||
            (!isNational(c) && !isProvincial(c))
    }
    val filtered = when(section) {
        "سراسری" -> iran.filter(::isNational)
        "استانی" -> iran.filter(::isProvincial)
        "ماهواره" -> iran.filter(::isSatellite)
        else -> iran
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("تلویزیون ایران", color = TextMain, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                Text(filtered.size.toString() + " شبکه در این بخش", color = SecondaryText, fontSize = 11.sp)
            }
            Surface(color = Panel, shape = RoundedCornerShape(13.dp)) {
                Text("🇮🇷", fontSize = 24.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
            }
        }
        Button(onClick = onMultiView, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Background),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Default.GridView, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("چندنمایی هم‌زمان شبکه‌ها")
        }
        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(15.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("همه", "سراسری", "استانی", "ماهواره").forEach { tab ->
                val selected = section == tab
                Surface(Modifier.weight(1f).clickable { onSectionChange(tab) },
                    color = if (selected) Gold else Color.Transparent, shape = RoundedCornerShape(11.dp)) {
                    Text(tab, color = if (selected) Background else SecondaryText,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 11.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        if (section == "سراسری") Text("شبکه‌های ملی صدا و سیما", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        else if (section == "استانی") Text("همه شبکه‌های استانی در یک فهرست", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        else if (section == "ماهواره") Text("شبکه‌های فارسی‌زبان و ماهواره‌ای", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f)) {
            ChannelList(filtered, onSelect = onSelect, onFavorite = onFavorite, onEdit = onEdit, onDelete = onDelete,
                onRefresh = onRefresh, isRefreshing = isRefreshing, lastRefresh = lastRefresh, largeCards = true)
        }
    }
}
@Composable
private fun RadioPlayerScreen(
    channel: Channel,
    player: ExoPlayer,
    useExternalPlayer: Boolean,
    onExternalPlayerChange: (Boolean) -> Unit,
    rememberPlayerChoice: Boolean,
    onRememberPlayerChoiceChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onFavorite: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val artworkSize = if (isLandscape) 68.dp else 116.dp
    val spectrumHeight = if (isLandscape) 42.dp else 104.dp
    val panelPadding = if (isLandscape) 8.dp else 14.dp
    val sectionGap = if (isLandscape) 4.dp else 12.dp
    var playing by remember(player) { mutableStateOf(player.isPlaying && !useExternalPlayer) }
    var volume by remember(player) { mutableFloatStateOf(player.volume.coerceIn(0f, 1f)) }
    var volumeBeforeMute by remember(player) { mutableFloatStateOf(if (player.volume > 0f) player.volume else 1f) }
    var isMuted by remember(player) { mutableStateOf(player.volume <= 0f) }
    var elapsedSeconds by remember(channel.url) { mutableLongStateOf(0L) }
    var recording by remember(channel.url) { mutableStateOf(HlsRecorderService.isRecording(channel.url)) }
    LaunchedEffect(channel.url) {
        while (true) {
            recording = HlsRecorderService.isRecording(channel.url)
            delay(500)
        }
    }
    var fullscreen by remember(channel.url) { mutableStateOf(false) }
    var showMoreMenu by remember(channel.url) { mutableStateOf(false) }
    var recordingDurationMinutes by remember(channel.url) { mutableIntStateOf(60) }
    var sleepTimerMinutes by remember(channel.url) { mutableIntStateOf(0) }
    LaunchedEffect(sleepTimerMinutes, channel.url) {
        if (sleepTimerMinutes > 0) {
            delay(sleepTimerMinutes * 60_000L)
            player.pause()
            playing = false
            sleepTimerMinutes = 0
            android.widget.Toast.makeText(context, "تایمر خواب رادیو فعال شد؛ پخش متوقف شد.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(player, useExternalPlayer) {
        while (true) {
            playing = !useExternalPlayer && player.isPlaying
            delay(350)
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            delay(1000)
            elapsedSeconds += 1
        }
    }
    val spectrum = rememberInfiniteTransition()
    val elapsedText = "%02d:%02d:%02d".format(
        elapsedSeconds / 3600, (elapsedSeconds / 60) % 60, elapsedSeconds % 60
    )
    Column(
        Modifier.fillMaxWidth()
            .then(if (isLandscape) Modifier else Modifier.verticalScroll(rememberScrollState()))
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Panel, Background, Background)), RoundedCornerShape(24.dp))
            .border(1.dp, Gold.copy(alpha = 0.38f), RoundedCornerShape(24.dp))
            .padding(panelPadding),
        verticalArrangement = Arrangement.spacedBy(sectionGap)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "بازگشت", tint = Gold) }
            Column(Modifier.weight(1f)) {
                Text("SALAR TV  •  رادیو", color = Gold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(channel.groupTitle.ifBlank { radioCategory(channel) }, color = SecondaryText, fontSize = 10.sp)
            }
            Surface(color = Color(0xFF123A2B), shape = RoundedCornerShape(50)) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FiberManualRecord, null, tint = Color(0xFF45E58A), modifier = Modifier.size(8.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (useExternalPlayer) "پخش‌کننده خارجی" else if (playing) "در حال پخش" else "آماده پخش",
                        color = if (playing || useExternalPlayer) Color(0xFF65E99A) else SecondaryText,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(artworkSize).background(Color.White, RoundedCornerShape(20.dp))
                .border(2.dp, Gold.copy(alpha = 0.75f), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                if (channel.logoUrl.isBlank() && channel.name.trim() == "رادیو ایران") {
                    Image(
                        painter = painterResource(id = R.drawable.radio_iran_logo),
                        contentDescription = "نشان رادیو ایران",
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    ChannelLogo(channel.logoUrl, "رادیو", if (isLandscape) 62.dp else 104.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(channel.name, color = TextMain, fontSize = if (isLandscape) 19.sp else 23.sp,
                    fontWeight = FontWeight.ExtraBold, maxLines = 2)
                Text(radioCategory(channel) + "  •  پخش زنده", color = SecondaryText, fontSize = 13.sp)
                Surface(color = Panel, shape = RoundedCornerShape(50.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Gold.copy(alpha = .35f))) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.GraphicEq, null, tint = Gold, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (useExternalPlayer) "در برنامهٔ خارجی پخش می‌شود" else if (playing) "در حال پخش ..." else "برای شروع پخش آماده است",
                            color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(spectrumHeight).padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            repeat(36) { index ->
                val animated = spectrum.animateFloat(
                    initialValue = 0.18f + ((index * 17) % 37) / 100f,
                    targetValue = 0.42f + ((index * 29) % 58) / 100f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 420 + (index % 5) * 90, delayMillis = (index * 19) % 320),
                        repeatMode = RepeatMode.Reverse
                    )
                )
                val barHeight = if (playing) (12f + animated.value * 82f) else 7f
                Box(Modifier.weight(1f).height(barHeight.dp).background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(SecondaryText.copy(alpha = .9f), Gold, Gold.copy(alpha = .45f))),
                    RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(elapsedText, color = TextMain, fontSize = 12.sp, modifier = Modifier.width(72.dp))
            Box(Modifier.weight(1f).height(7.dp).background(SecondaryText.copy(alpha = .22f), RoundedCornerShape(50))) {
                Box(Modifier.fillMaxWidth(if (playing) 0.12f else 0.03f).fillMaxHeight().background(Gold, RoundedCornerShape(50)))
            }
            Text("LIVE", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(42.dp), textAlign = TextAlign.End)
        }
        Row(
            Modifier.fillMaxWidth().background(Panel.copy(alpha = .82f), RoundedCornerShape(18.dp))
                .padding(horizontal = 8.dp, vertical = if (isLandscape) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.Default.SkipPrevious, "ایستگاه قبلی", tint = TextMain, modifier = Modifier.size(26.dp))
            }
            IconButton(
                onClick = {
                    if (useExternalPlayer) {
                        onExternalPlayerChange(false)
                    } else {
                        if (player.isPlaying) player.pause() else player.play()
                        playing = player.isPlaying
                    }
                },
                modifier = Modifier.size(if (isLandscape) 46.dp else 54.dp).background(Gold.copy(alpha = .18f), RoundedCornerShape(50.dp))
                    .border(2.dp, Gold, RoundedCornerShape(50.dp))
            ) {
                Icon(if (!useExternalPlayer && playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (useExternalPlayer) "بازگشت به پخش داخلی" else if (playing) "توقف" else "پخش",
                    tint = Gold, modifier = Modifier.size(if (isLandscape) 27.dp else 32.dp))
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.SkipNext, "ایستگاه بعدی", tint = TextMain, modifier = Modifier.size(26.dp))
            }
            IconButton(onClick = onFavorite) {
                Icon(if (channel.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    "علاقه‌مندی", tint = if (channel.favorite) Gold else TextMain)
            }
            Box {
                IconButton(onClick = { showMoreMenu = true }) {
                    Icon(Icons.Default.MoreVert, "تنظیمات بیشتر", tint = Gold, modifier = Modifier.size(27.dp))
                }
                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.width(220.dp)) {
                                Text(if (useExternalPlayer) "بلندی صدا را در برنامهٔ خارجی تنظیم کن" else "بلندی صدا",
                                    color = TextMain, fontSize = 12.sp)
                                if (!useExternalPlayer) Slider(
                                    value = volume.coerceIn(0f, 1f),
                                    onValueChange = {
                                        volume = it
                                        player.volume = it
                                        isMuted = it <= 0f
                                        if (it > 0f) volumeBeforeMute = it
                                    },
                                    valueRange = 0f..1f
                                )
                            }
                        },
                        onClick = {}
                    )
                    DropdownMenuItem(
                        text = { Text(if (isMuted || volume <= 0f) "وصل کردن صدا" else "قطع صدا") },
                        leadingIcon = { Icon(if (isMuted || volume <= 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null) },
                        onClick = {
                            if (isMuted || player.volume <= 0f) {
                                val restored = volumeBeforeMute.coerceIn(0.05f, 1f)
                                volume = restored
                                player.volume = restored
                                isMuted = false
                            } else {
                                volumeBeforeMute = player.volume.coerceIn(0.05f, 1f)
                                volume = 0f
                                player.volume = 0f
                                isMuted = true
                            }
                            showMoreMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("مدت ضبط: $recordingDurationMinutes دقیقه") },
                        leadingIcon = { Icon(Icons.Default.Schedule, null) },
                        onClick = {
                            recordingDurationMinutes = when (recordingDurationMinutes) {
                                15 -> 30
                                30 -> 60
                                60 -> 120
                                120 -> 360
                                else -> 15
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (recording) "توقف ضبط" else "ضبط رادیو") },
                        leadingIcon = { Icon(if (recording) Icons.Default.Stop else Icons.Default.Radio, null) },
                        onClick = {
                            val intent = Intent(context, HlsRecorderService::class.java).apply {
                                putExtra("name", channel.name)
                                putExtra("url", channel.url)
                                putExtra("duration", recordingDurationMinutes)
                                if (recording) action = HlsRecorderService.ACTION_STOP_RECORDING
                            }
                            runCatching {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                                else context.startService(intent)
                                recording = !recording
                            }.onFailure {
                                android.widget.Toast.makeText(context, if (recording) "توقف ضبط ممکن نشد." else "شروع ضبط ممکن نشد.",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            showMoreMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("تایمر خواب: " + if (sleepTimerMinutes == 0) "خاموش" else "$sleepTimerMinutes دقیقه") },
                        leadingIcon = { Icon(Icons.Default.Bedtime, null) },
                        enabled = !useExternalPlayer,
                        onClick = {
                            sleepTimerMinutes = when (sleepTimerMinutes) {
                                0 -> 15
                                15 -> 30
                                30 -> 60
                                60 -> 90
                                else -> 0
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (useExternalPlayer) "بازگشت به پخش‌کننده داخلی" else "پخش با برنامهٔ خارجی") },
                        leadingIcon = { Icon(if (useExternalPlayer) Icons.Default.PlayCircle else Icons.Default.OpenInNew, null) },
                        onClick = {
                            onExternalPlayerChange(!useExternalPlayer)
                            showMoreMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (rememberPlayerChoice) "عدم ذخیره انتخاب پخش‌کننده" else "ذخیره انتخاب پخش‌کننده") },
                        leadingIcon = { Icon(Icons.Default.Bookmark, null) },
                        onClick = {
                            onRememberPlayerChoiceChange(!rememberPlayerChoice)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (fullscreen) "خروج از تمام‌صفحه" else "تمام‌صفحه") },
                        leadingIcon = { Icon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, null) },
                        onClick = {
                            fullscreen = !fullscreen
                            val activity = context as? Activity
                            activity?.requestedOrientation = if (fullscreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            activity?.window?.decorView?.systemUiVisibility = if (fullscreen)
                                (android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
                                else 0
                            showMoreMenu = false
                        }
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Panel.copy(alpha = .9f), RoundedCornerShape(16.dp))
            .border(1.dp, Gold.copy(alpha = .22f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = if (isLandscape) 6.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Radio, null, tint = Gold, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name + "  •  " + radioCategory(channel), color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(if (useExternalPlayer) "پخش از برنامهٔ خارجی انتخاب‌شده"
                    else if (playing) "پخش زنده از SALAR TV" else "برای آغاز پخش، دکمهٔ پخش را بزن",
                    color = SecondaryText, fontSize = 10.sp)
            }
            Text("SALAR TV", color = Gold, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
        }
    }
}

@Composable
// Reads optional tvg-logo URLs from M3U and renders a safe TV/radio fallback.
private fun ChannelLogo(logoUrl: String, kind: String, size: androidx.compose.ui.unit.Dp = 42.dp) {
    var bitmap by remember(logoUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(logoUrl) {
        bitmap = if (logoUrl.startsWith("https://") || logoUrl.startsWith("http://")) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val connection = URL(logoUrl).openConnection()
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.getInputStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
        } else null
    }
    Box(
        Modifier.size(size).background(Panel, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "لوگوی شبکه",
                modifier = Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit)
        } else {
            Icon(if (kind == "رادیو") Icons.Default.Radio else Icons.Default.Tv,
                contentDescription = null, tint = Gold, modifier = Modifier.size(size * 0.55f))
        }
    }
}

@Composable
private fun VpnBadge() {
    Surface(
        color = Color(0xFF3A2D1A),
        shape = RoundedCornerShape(5.dp),
        modifier = Modifier.padding(start = 5.dp)
    ) {
        Text(
            "VPN",
            color = Color(0xFFFFD27A),
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun ChannelList(channels: List<Channel>, onSelect: (Channel) -> Unit, onFavorite: (Channel) -> Unit,
                onEdit: (Channel) -> Unit = {}, onDelete: (Channel) -> Unit = {},
                onRefresh: (() -> Unit)? = null, isRefreshing: Boolean = false, lastRefresh: String = "",
                largeCards: Boolean = false) {
    var searchQuery by remember { mutableStateOf("") }
    if (channels.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("موردی برای نمایش وجود ندارد.", color = SecondaryText)
            if (onRefresh != null) Button(onClick = onRefresh, enabled = !isRefreshing,
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                if (isRefreshing) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
                else Icon(Icons.Default.Sync, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (isRefreshing) "در حال دریافت فهرست..." else "بروزرسانی شبکه‌ها")
            }
        }
    } else {
        val visibleChannels = channels.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.country.contains(searchQuery, ignoreCase = true) ||
                categoryForChannel(it).contains(searchQuery, ignoreCase = true)
        }
        val sections = visibleChannels.groupBy { channel ->
            if (channel.kind == "رادیو") {
                "${channel.country.ifBlank { "سایر" }} / رادیو"
            } else {
                "${channel.country.ifBlank { "سایر" }} / ${categoryForChannel(channel)}"
            }
        }.toSortedMap(compareBy<String> { sectionSortOrder(it) }.thenBy { it })
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRefresh != null) item(key = "refresh_channels") {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Button(onClick = onRefresh, enabled = !isRefreshing, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                        if (isRefreshing) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
                        else Icon(Icons.Default.Sync, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isRefreshing) "در حال دریافت فهرست تازه..." else "بروزرسانی شبکه‌ها")
                    }
                    if (lastRefresh.isNotBlank()) Text("آخرین بروزرسانی موفق: $lastRefresh", color = MutedText, fontSize = 10.sp)
                }
            }
            item(key = "channel_search") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("جست‌وجوی شبکه، کشور یا موضوع") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }
                )
            }
            if (visibleChannels.isEmpty()) item { Text("شبکه‌ای با این عبارت پیدا نشد.", color = SecondaryText) }
            sections.forEach { (sectionTitle, sectionChannels) ->
                item(key = "section_${sectionTitle}") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (sectionTitle.endsWith("رادیو")) Icons.Default.Radio else Icons.Default.Tv,
                            null, tint = Gold, modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(sectionTitle, color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.weight(1f))
                        Text("${sectionChannels.size} شبکه", color = MutedText, fontSize = 11.sp)
                    }
                    Divider(color = Gold.copy(alpha = 0.28f))
                }
                items(
                    sectionChannels.sortedWith(
                        compareBy<Channel> { channelSortOrder(it) }.thenBy { it.name.lowercase(Locale.ROOT) }
                    ).chunked(if (largeCards) 2 else 1),
                    key = { rowChannels -> rowChannels.first().url }
                ) { rowChannels ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowChannels.forEach { c ->
                            if (largeCards) {
                                Card(
                                    modifier = Modifier.weight(1f).height(178.dp).clickable { onSelect(c) },
                                    colors = CardDefaults.cardColors(containerColor = Panel),
                                    shape = RoundedCornerShape(18.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Gold.copy(alpha = .48f))
                                ) {
                                    Column(
                                        Modifier.fillMaxSize().padding(9.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        ChannelLogo(c.logoUrl, c.kind, size = 86.dp)
                                        Row(
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                c.name,
                                                color = TextMain,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                maxLines = 2,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (c.vpnRequired) VpnBadge()
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = { onFavorite(c) }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Default.Favorite, "علاقه‌مندی",
                                                    tint = if (c.favorite) Gold else MutedText, modifier = Modifier.size(17.dp))
                                            }
                                            IconButton(onClick = { onEdit(c) }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Default.Edit, "ویرایش", tint = SecondaryText, modifier = Modifier.size(17.dp))
                                            }
                                            IconButton(onClick = { onDelete(c) }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Default.Delete, "حذف", tint = Color(0xFFE57373), modifier = Modifier.size(17.dp))
                                            }
                                        }
                                    }
                                }
                            } else {
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { onSelect(c) },
                                    colors = CardDefaults.cardColors(containerColor = Panel),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        ChannelLogo(c.logoUrl, c.kind)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(c.name, color = TextMain, fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f))
                                                if (c.vpnRequired) VpnBadge()
                                            }
                                            Text("${c.country} • ${c.kind}", color = MutedText, fontSize = 11.sp)
                                        }
                                        IconButton(onClick = { onFavorite(c) }) {
                                            Icon(Icons.Default.Favorite, null, tint = if (c.favorite) Gold else MutedText)
                                        }
                                        IconButton(onClick = { onEdit(c) }) { Icon(Icons.Default.Edit, "ویرایش", tint = SecondaryText) }
                                        IconButton(onClick = { onDelete(c) }) { Icon(Icons.Default.Delete, "حذف", tint = Color(0xFFE57373)) }
                                    }
                                }
                            }
                        }
                        if (largeCards && rowChannels.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun AddSourcesPage(selectedM3uName: String, onAdd: (Channel) -> Unit, onImport: () -> Unit) {
    var mode by remember { mutableStateOf("url") }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var backupUrl by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("ایران") }
    var kind by remember { mutableStateOf("تلویزیون") }
    var vpnRequired by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var m3uInputMode by remember { mutableStateOf("file") }
    var m3uUrl by remember { mutableStateOf("") }
    var m3uUrlBusy by remember { mutableStateOf(false) }
    var m3uUrlStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مدیریت منابع پخش", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = mode == "url", onClick = { mode = "url" }, label = { Text("لینک مستقیم") })
            FilterChip(selected = mode == "xtream", onClick = { mode = "xtream" }, label = { Text("سرور IPTV") })
            FilterChip(selected = mode == "file", onClick = { mode = "file" }, label = { Text("فایل M3U") })
        }
        when (mode) {
            "url" -> {
                OutlinedTextField(name, { name = it }, label = { Text("نام شبکه / ایستگاه") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text("سرور اول / لینک اصلی") }, placeholder = { Text("https://example.com/live.m3u8") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
                OutlinedTextField(backupUrl, { backupUrl = it }, label = { Text("سرور دوم / لینک جایگزین (اختیاری)") }, placeholder = { Text("https://backup.example/live.m3u8") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("این لینک به VPN نیاز دارد", color = TextMain, fontSize = 13.sp)
                        Text("فقط اگر نیاز آن را آزمایش و تأیید کرده‌اید فعال کنید.", color = MutedText, fontSize = 10.sp)
                    }
                    Switch(checked = vpnRequired, onCheckedChange = { vpnRequired = it })
                }
                Button(enabled = !busy, onClick = {
                    val clean = url.trim()
                    if (!(clean.startsWith("https://") || clean.startsWith("http://"))) status = "آدرس معتبر http/https را وارد کنید."
                    else if (clean.substringBefore("?").endsWith(".m3u", true) || clean.substringBefore("?").endsWith(".m3u8", true)) {
                        busy = true; status = "در حال دریافت فهرست M3U از اینترنت…"
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching {
                                val connection = URL(clean).openConnection()
                                connection.connectTimeout = 12000; connection.readTimeout = 25000
                                connection.getInputStream().bufferedReader(Charsets.UTF_8).use { parseM3u(it.readText()) }
                            } }
                            result.onSuccess { imported ->
                                if (imported.isEmpty()) status = "فهرست دریافت شد اما شبکه قابل‌شناسایی نداشت."
                                else { imported.forEach(onAdd); status = "تعداد ${imported.size} شبکه از فهرست اینترنتی اضافه شد." }
                            }.onFailure { err -> status = "دریافت فهرست ناموفق: ${err.message ?: "خطای شبکه"}" }
                            busy = false
                        }
                    } else if (backupUrl.isNotBlank() &&
                        !(backupUrl.trim().startsWith("https://") || backupUrl.trim().startsWith("http://"))) {
                        status = "آدرس سرور دوم باید با http یا https شروع شود."
                    } else if (name.isNotBlank()) {
                        onAdd(Channel(name.trim(), clean, country, kind, vpnRequired = vpnRequired, backupUrl = backupUrl.trim()))
                        name = ""; url = ""; backupUrl = ""; vpnRequired = false
                        status = "شبکه با سرور اول و دوم ذخیره شد. منبع فعال را از بخش ویرایش شبکه انتخاب کنید."
                    } else status = "برای لینک پخش مستقیم، نام شبکه را وارد کنید."
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text(if (busy) "در حال دریافت…" else "ذخیره لینک / دریافت فهرست", color = Color.Black) }
            }
            "xtream" -> {
                OutlinedTextField(server, { server = it }, label = { Text("آدرس سرور (با پورت در صورت نیاز)") }, placeholder = { Text("http://example.com:8080") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
                OutlinedTextField(username, { username = it }, label = { Text("نام کاربری") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("رمز عبور") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Text("اطلاعات ورود برای دریافت فهرست استفاده می‌شود و در تنظیمات ذخیره نمی‌شود.", color = MutedText, fontSize = 11.sp)
                Button(enabled = !busy, onClick = {
                    val base = server.trim().trimEnd('/')
                    if (!(base.startsWith("http://") || base.startsWith("https://")) || username.isBlank() || password.isBlank()) status = "آدرس سرور، نام کاربری و رمز عبور را کامل وارد کنید."
                    else {
                        busy = true; status = "در حال اتصال و دریافت شبکه‌های زنده…"
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching {
                                val u = URLEncoder.encode(username.trim(), "UTF-8")
                                val p = URLEncoder.encode(password, "UTF-8")
                                fun request(action: String): JSONArray {
                                    val conn = (URL("$base/player_api.php?username=$u&password=$p&action=$action").openConnection() as HttpURLConnection)
                                    conn.connectTimeout = 12000; conn.readTimeout = 20000
                                    return try {
                                        val code = conn.responseCode
                                        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                                        if (code !in 200..299) error("پاسخ سرور: HTTP $code")
                                        JSONArray(body)
                                    } finally { conn.disconnect() }
                                }
                                val categories = request("get_live_categories")
                                val categoryNames = mutableMapOf<String, String>()
                                for (i in 0 until categories.length()) { val c = categories.optJSONObject(i) ?: continue; categoryNames[c.optString("category_id")] = c.optString("category_name") }
                                val streams = request("get_live_streams")
                                val imported = mutableListOf<Channel>()
                                for (i in 0 until streams.length()) {
                                    val item = streams.optJSONObject(i) ?: continue
                                    val id = item.optString("stream_id")
                                    if (id.isBlank() || id == "null") continue
                                    val streamName = item.optString("name", "شبکه $id")
                                    val streamUrl = "$base/live/$u/$p/$id.ts"
                                    imported.add(Channel(streamName, streamUrl, country, "تلویزیون", logoUrl = item.optString("stream_icon"), groupTitle = categoryNames[item.optString("category_id")].orEmpty().ifBlank { "سرور IPTV" }))
                                }
                                if (imported.isEmpty()) error("فهرست شبکه زنده‌ای از سرور دریافت نشد.")
                                imported
                            } }
                            result.onSuccess { imported -> imported.forEach(onAdd); status = "تعداد ${imported.size} شبکه زنده دریافت و اضافه شد." }
                            result.onFailure { err -> status = "اتصال ناموفق: ${err.message ?: "خطای ناشناخته"}" }
                            busy = false
                        }
                    }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text(if (busy) "در حال دریافت…" else "اتصال و دریافت شبکه‌های زنده", color = Color.Black) }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = m3uInputMode == "file", onClick = { m3uInputMode = "file" }, label = { Text("انتخاب فایل") })
                    FilterChip(selected = m3uInputMode == "url", onClick = { m3uInputMode = "url" }, label = { Text("ورود لینک اینترنتی") })
                }
                if (m3uInputMode == "file") {
                    Text("فایل M3U یا M3U8 را از حافظه گوشی انتخاب کنید.", color = SecondaryText)
                    OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(8.dp)); Text("انتخاب فایل M3U / M3U8") }
                    OutlinedTextField(value = selectedM3uName, onValueChange = {}, readOnly = true, label = { Text("فایل انتخاب‌شده و نتیجه واردکردن") }, placeholder = { Text("نام فایل و تعداد شبکه‌ها اینجا نمایش داده می‌شود") }, modifier = Modifier.fillMaxWidth(), singleLine = false)
                } else {
                    Text("آدرس اینترنتی فهرست M3U یا M3U8 را وارد کنید.", color = SecondaryText)
                    OutlinedTextField(
                        value = m3uUrl, onValueChange = { m3uUrl = it },
                        label = { Text("لینک فهرست M3U / M3U8") },
                        placeholder = { Text("https://example.com/playlist.m3u") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true
                    )
                    Button(enabled = !m3uUrlBusy, onClick = {
                        val clean = m3uUrl.trim()
                        if (!(clean.startsWith("https://") || clean.startsWith("http://"))) {
                            m3uUrlStatus = "لینک معتبر http یا https وارد کنید."
                        } else {
                            m3uUrlBusy = true
                            m3uUrlStatus = "در حال دریافت فهرست…"
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { runCatching {
                                    val connection = (URL(clean).openConnection() as HttpURLConnection)
                                    connection.connectTimeout = 12000
                                    connection.readTimeout = 25000
                                    try {
                                        val code = connection.responseCode
                                        if (code !in 200..299) error("پاسخ سرور: HTTP $code")
                                        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                                        require(body.trimStart().startsWith("#EXTM3U", ignoreCase = true)) { "محتوای آدرس، فهرست معتبر M3U نیست." }
                                        parseM3u(body)
                                    } finally { connection.disconnect() }
                                } }
                                result.onSuccess { imported ->
                                    if (imported.isEmpty()) m3uUrlStatus = "فهرست دریافت شد اما شبکه‌ای برای افزودن پیدا نشد."
                                    else {
                                        imported.forEach(onAdd)
                                        m3uUrlStatus = "${imported.size} شبکه از لینک اینترنتی اضافه شد."
                                    }
                                }.onFailure { err -> m3uUrlStatus = "دریافت ناموفق: ${err.message ?: "خطای شبکه"}" }
                                m3uUrlBusy = false
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold)) {
                        Text(if (m3uUrlBusy) "در حال دریافت…" else "دریافت و افزودن فهرست", color = Color.Black)
                    }
                    if (m3uUrlStatus.isNotBlank()) Text(m3uUrlStatus, color = Gold, fontSize = 12.sp)
                }
            }
        }
        if (mode != "xtream") {
            Text("کشور", color = Gold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(listOf("ایران", "ترکیه", "آذربایجان", "عربستان", "امارات", "قطر", "کویت", "بحرین", "عمان", "عراق", "اردن", "لبنان", "سوریه", "فلسطین", "مصر", "مراکش", "الجزایر", "تونس", "لیبی", "یمن", "سودان", "اسرائیل", "فارسی‌زبان خارج از ایران", "سایر")) { option -> FilterChip(selected = country == option, onClick = { country = option }, label = { Text(option) }) } }
            Text("نوع منبع", color = Gold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(selected = kind == "تلویزیون", onClick = { kind = "تلویزیون" }, label = { Text("تلویزیون") }); FilterChip(selected = kind == "رادیو", onClick = { kind = "رادیو" }, label = { Text("رادیو") }) }
        }
        if (status.isNotBlank()) Text(status, color = if (status.startsWith("اتصال ناموفق")) Color(0xFFFFCC80) else Gold, fontSize = 12.sp)
        Text("فقط منابع رسمی یا لینک‌هایی را وارد کنید که مجوز استفاده از آن‌ها را دارید.", color = MutedText, fontSize = 11.sp)
    }
}

@Composable
fun MorePage(onSchedule: () -> Unit, onAbout: () -> Unit, onSources: () -> Unit,
             onRecordings: () -> Unit, onLiveDubbing: () -> Unit, onSettings: () -> Unit,
             onBackupExport: () -> Unit, onBackupImport: () -> Unit, onPilgrimage: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("امکانات بیشتر", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("زیارت آنلاین", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("منابع رسمی پخش اماکن مذهبی از پیش اضافه شده‌اند؛ مکان یا لینک تازه هم می‌توانی اضافه کنی.", color = SecondaryText, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onPilgrimage, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold)) {
                    Icon(Icons.Default.Place, null, tint = Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text("ورود به زیارت آنلاین", color = Color.Black)
                }
            }
        }
        MoreButton("تنظیمات", Icons.Default.Settings, onSettings)
        MoreButton("مترجم و دوبلور هوشمند زنده", Icons.Default.Translate, onLiveDubbing)
        MoreButton("افزودن لینک و سرور", Icons.Default.AddLink, onSources)
        MoreButton("زمان‌بندی ضبط", Icons.Default.CalendarMonth, onSchedule)
        MoreButton("فایل‌های ضبط‌شده", Icons.Default.VideoLibrary, onRecordings)
        MoreButton("تهیه نسخه پشتیبان", Icons.Default.Backup, onBackupExport)
        MoreButton("بازیابی نسخه پشتیبان", Icons.Default.Restore, onBackupImport)
        MoreButton("درباره سازنده", Icons.Default.Info, onAbout)
        Text("زبان‌های زیرنویس قابل ترجمه به فارسی: انگلیسی، ترکی استانبولی، ترکی آذربایجانی و عبری", color = SecondaryText, fontSize = 12.sp)
    }
}


@Composable
private fun LiveSubtitleTranslationOverlay(player: ExoPlayer, modifier: Modifier = Modifier) {
    var translatedText by remember(player) { mutableStateOf("") }
    var translationStatus by remember(player) { mutableStateOf("در انتظار زیرنویس شبکه…") }

    DisposableEffect(player) {
        val languageIdentifier = LanguageIdentification.getClient()
        var activeTranslator: Translator? = null
        var activeSourceLanguage: String? = null
        var lastSourceText = ""
        var requestId = 0

        val listener = object : Player.Listener {
            private fun selectFirstAvailableSubtitleTrack() {
                val textGroups = player.currentTracks.groups
                    .filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
                if (textGroups.any { group -> (0 until group.length).any { group.isTrackSelected(it) } }) return
                for (group in textGroups) {
                    val firstSupported = (0 until group.length).firstOrNull { group.isTrackSupported(it) }
                    if (firstSupported != null) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(
                                group.mediaTrackGroup, listOf(firstSupported)
                            ))
                            .build()
                        return
                    }
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                selectFirstAvailableSubtitleTrack()
            }

            override fun onCues(cueGroup: CueGroup) {
                val sourceText = cueGroup.cues
                    .mapNotNull { it.text?.toString()?.trim()?.takeIf { text -> text.isNotBlank() } }
                    .joinToString(" ")
                if (sourceText.isBlank()) {
                    translatedText = ""
                    return
                }
                if (sourceText == lastSourceText) return
                lastSourceText = sourceText
                val thisRequest = ++requestId
                translationStatus = "در حال تشخیص زبان زیرنویس…"

                val selectedLanguage = player.currentTracks.groups
                    .asSequence()
                    .filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
                    .mapNotNull { group ->
                        (0 until group.length)
                            .firstOrNull { group.isTrackSelected(it) }
                            ?.let { group.getTrackFormat(it).language }
                    }
                    .firstOrNull { !it.isNullOrBlank() && it != "und" }

                fun translateFrom(languageTag: String) {
                    if (thisRequest != requestId) return
                    val baseLanguageTag = languageTag.substringBefore("-").lowercase()
                    val normalizedLanguageTag = if (baseLanguageTag == "iw" || baseLanguageTag == "heb") "he" else languageTag
                    val sourceLanguage = TranslateLanguage.fromLanguageTag(normalizedLanguageTag)
                    if (sourceLanguage == null || sourceLanguage !in TranslateLanguage.getAllLanguages()) {
                        translationStatus = "زبان این زیرنویس در موتور ترجمه پشتیبانی نمی‌شود."
                        translatedText = ""
                        return
                    }
                    if (sourceLanguage == TranslateLanguage.PERSIAN) {
                        translatedText = sourceText
                        translationStatus = "زیرنویس فارسی"
                        return
                    }
                    if (activeTranslator == null || activeSourceLanguage != sourceLanguage) {
                        activeTranslator?.close()
                        activeTranslator = Translation.getClient(
                            TranslatorOptions.Builder()
                                .setSourceLanguage(sourceLanguage)
                                .setTargetLanguage(TranslateLanguage.PERSIAN)
                                .build()
                        )
                        activeSourceLanguage = sourceLanguage
                    }
                    val translator = activeTranslator ?: return
                    translationStatus = "در حال آماده‌سازی مدل ترجمه…"
                    translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
                        .addOnSuccessListener {
                            if (thisRequest != requestId) return@addOnSuccessListener
                            translationStatus = "در حال ترجمه…"
                            translator.translate(sourceText)
                                .addOnSuccessListener { result ->
                                    if (thisRequest == requestId) {
                                        translatedText = result
                                        translationStatus = ""
                                    }
                                }
                                .addOnFailureListener {
                                    if (thisRequest == requestId) translationStatus = "ترجمه این بخش انجام نشد."
                                }
                        }
                        .addOnFailureListener {
                            if (thisRequest == requestId) {
                                translationStatus = "دانلود مدل ترجمه ناموفق بود؛ اتصال اینترنت را بررسی کنید."
                            }
                        }
                }

                if (!selectedLanguage.isNullOrBlank()) {
                    translateFrom(selectedLanguage)
                } else {
                    languageIdentifier.identifyLanguage(sourceText)
                        .addOnSuccessListener { detected ->
                            if (thisRequest != requestId) return@addOnSuccessListener
                            if (detected == "und") translationStatus = "زبان زیرنویس شناسایی نشد."
                            else translateFrom(detected)
                        }
                        .addOnFailureListener {
                            if (thisRequest == requestId) translationStatus = "تشخیص زبان زیرنویس ناموفق بود."
                        }
                }
            }
        }
        player.addListener(listener)
        // When Persian translation is enabled, choose a supported subtitle track automatically.
        listener.run { onTracksChanged(player.currentTracks) }
        onDispose {
            player.removeListener(listener)
            activeTranslator?.close()
            languageIdentifier.close()
        }
    }

    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (translatedText.isNotBlank()) {
            Text(translatedText, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        if (translationStatus.isNotBlank()) {
            Text(translationStatus, color = Color(0xFFFFDFA6), fontSize = 10.sp)
        }
    }
}

@Composable
fun MultiViewPage(channels: List<Channel>, themeMode: String) {
    val context = LocalContext.current
    val activity = context as? Activity
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    var layoutCount by remember { mutableIntStateOf(2) }
    var fullScreenSlot by remember { mutableIntStateOf(-1) }
    val selectedChannels = remember {
        mutableStateListOf<Channel?>().apply {
            repeat(9) { index -> add(channels.getOrNull(index)) }
        }
    }
    // The channel catalogue can arrive asynchronously after this screen is first composed.
    // Fill only empty slots so late loading does not erase the user's existing selections.
    LaunchedEffect(channels) {
        for (index in 0 until 9) {
            if (selectedChannels[index] == null) {
                selectedChannels[index] = channels.getOrNull(index)
            }
        }
    }
    val players = remember {
        List(9) {
            ExoPlayer.Builder(context)
                // Apply the same MEDIA usage as the primary player so Android's
                // playback-capture path can also hear whichever multiview slot is audible.
                .setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    false
                )
                .build()
        }
    }
    var audioMixMode by remember { mutableStateOf(false) }
    var primaryAudioSlot by remember { mutableIntStateOf(0) }
    val slotVolumes = remember { mutableStateListOf<Float>().apply { repeat(9) { add(1f) } } }

    DisposableEffect(activity, players) {
        val previousOrientation = activity?.requestedOrientation
        val decorView = activity?.window?.decorView
        val previousSystemUi = decorView?.systemUiVisibility ?: 0
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
        decorView?.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        onDispose {
            players.forEach { it.release() }
            decorView?.systemUiVisibility = previousSystemUi
            if (previousOrientation != null) activity?.requestedOrientation = previousOrientation
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black)
            .then(if (fullScreenSlot >= 0) Modifier else Modifier.padding(5.dp)),
        verticalArrangement = Arrangement.spacedBy(if (fullScreenSlot >= 0) 0.dp else 4.dp)
    ) {
        if (fullScreenSlot < 0) {
            Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("چندنمایی شبکه‌ها", color = Gold, fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                listOf(2, 4, 9).forEach { count ->
                    val active = layoutCount == count
                    TextButton(onClick = { layoutCount = count; fullScreenSlot = -1 },
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp)) {
                        Text("$count تایی", color = if (active) Gold else SecondaryText,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, fontSize = 11.sp)
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                MultiViewSlot(
                    title = "نمای تمام‌صفحه",
                    channels = channels,
                    selected = selectedChannels[fullScreenSlot],
                    onSelect = { selectedChannels[fullScreenSlot] = it },
                    player = players[fullScreenSlot],
                    slotIndex = fullScreenSlot,
                    rainbowTheme = themeMode == "rainbow",
                    audioMixMode = audioMixMode,
                    primaryAudioSlot = primaryAudioSlot,
                    slotVolume = slotVolumes[fullScreenSlot],
                    onVolumeChange = { slotVolumes[fullScreenSlot] = it },
                    onChoosePrimaryAudio = { primaryAudioSlot = fullScreenSlot; audioMixMode = false },
                    onEnableAudioMix = { audioMixMode = true },
                    onFullscreen = { fullScreenSlot = -1 },
                    modifier = Modifier.fillMaxSize(),
                    compact = false,
                    fullScreen = true
                )
                IconButton(
                    onClick = { fullScreenSlot = -1 },
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(10.dp).size(38.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                ) {
                    Icon(Icons.Default.GridView, "بازگشت به چندنما", tint = Gold)
                }
            }
        }
        if (fullScreenSlot < 0) {
            val visibleSlots = when (layoutCount) {
                2 -> listOf(0, 1)
                4 -> (0 until 4).toList()
                else -> (0 until 9).toList()
            }
            // Two-screen mode stacks vertically in portrait and sits side-by-side in landscape.
            val columns = when (layoutCount) { 2 -> if (isPortrait) 1 else 2; 4 -> 2; else -> 3 }
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleSlots.chunked(columns).forEachIndexed { rowIndex, rowSlots ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        rowSlots.forEach { slotIndex ->
                            MultiViewSlot(
                                title = "شبکه ${slotIndex + 1}",
                                channels = channels,
                                selected = selectedChannels[slotIndex],
                                onSelect = { selectedChannels[slotIndex] = it },
                                player = players[slotIndex],
                                slotIndex = slotIndex,
                                rainbowTheme = themeMode == "rainbow",
                                audioMixMode = audioMixMode,
                                primaryAudioSlot = primaryAudioSlot,
                                slotVolume = slotVolumes[slotIndex],
                                onVolumeChange = { slotVolumes[slotIndex] = it },
                                onChoosePrimaryAudio = { primaryAudioSlot = slotIndex; audioMixMode = false },
                                onEnableAudioMix = { audioMixMode = true },
                                onFullscreen = { fullScreenSlot = slotIndex },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                compact = layoutCount == 9
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiViewSlot(
    title: String,
    channels: List<Channel>,
    selected: Channel?,
    onSelect: (Channel?) -> Unit,
    player: ExoPlayer,
    slotIndex: Int,
    rainbowTheme: Boolean,
    audioMixMode: Boolean,
    primaryAudioSlot: Int,
    slotVolume: Float,
    onVolumeChange: (Float) -> Unit,
    onChoosePrimaryAudio: () -> Unit,
    onEnableAudioMix: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    fullScreen: Boolean = false
) {
    var showPicker by remember { mutableStateOf(false) }
    var showCardMenu by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val context = LocalContext.current
    val filteredChannels = remember(channels, searchQuery) {
        channels.filter {
            it.name.contains(searchQuery.trim(), ignoreCase = true) ||
                it.country.contains(searchQuery.trim(), ignoreCase = true) ||
                it.groupTitle.contains(searchQuery.trim(), ignoreCase = true)
        }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        modifier = modifier,
        shape = RoundedCornerShape(if (fullScreen) 0.dp else if (compact) 7.dp else 12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp,
            if (rainbowTheme && !fullScreen) listOf(Color(0xFFFF647C), Color(0xFFFFB45C), Color(0xFFFFE36E), Color(0xFF62D99B), Color(0xFF58C9FF), Color(0xFF9B83FF), Color(0xFFE783D5), Color(0xFF70D6D0), Color(0xFFB6C5FF))[slotIndex % 9].copy(alpha = 0.82f)
            else Gold.copy(alpha = 0.42f))
    ) {
        Column(Modifier.fillMaxSize().padding(
            if (fullScreen) 0.dp else if (compact) 3.dp else 6.dp
        ), verticalArrangement = Arrangement.spacedBy(if (fullScreen) 0.dp else 2.dp)) {
            if (!fullScreen) {
                Row(Modifier.fillMaxWidth().height(if (compact) 25.dp else 32.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(selected?.name ?: title, color = TextMain,
                        fontSize = if (compact) 8.sp else 11.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { searchQuery = ""; showPicker = true },
                        modifier = Modifier.size(if (compact) 25.dp else 30.dp)) {
                        Icon(Icons.Default.Search, "انتخاب شبکه", tint = Gold,
                            modifier = Modifier.size(if (compact) 14.dp else 18.dp))
                    }
                    IconButton(onClick = onFullscreen,
                        modifier = Modifier.size(if (compact) 25.dp else 30.dp)) {
                        Icon(Icons.Default.Fullscreen, "تمام‌صفحه", tint = Gold,
                            modifier = Modifier.size(if (compact) 14.dp else 18.dp))
                    }
                }
            }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = if (fullScreen) Modifier.fillMaxSize() else Modifier.weight(1f).fillMaxWidth()
            )
            if (!fullScreen) {
                Row(Modifier.fillMaxWidth().height(if (compact) 30.dp else 38.dp)
                    .background(Panel, RoundedCornerShape(8.dp)).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(if (audioMixMode) "میکس صدا" else if (primaryAudioSlot == slotIndex) "صدای اصلی" else "بی‌صدا",
                        color = if (audioMixMode || primaryAudioSlot == slotIndex) Gold else SecondaryText,
                        fontSize = if (compact) 8.sp else 10.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    IconButton(onClick = { showCardMenu = true }, modifier = Modifier.size(if (compact) 26.dp else 32.dp)) {
                        Icon(Icons.Default.MoreVert, "امکانات شبکه", tint = Gold,
                            modifier = Modifier.size(if (compact) 15.dp else 19.dp))
                    }
                    DropdownMenu(expanded = showCardMenu, onDismissRequest = { showCardMenu = false }) {
                        DropdownMenuItem(text = { Text(if (isMuted) "وصل کردن صدای این شبکه" else "قطع صدای این شبکه") },
                            leadingIcon = { Icon(if (isMuted) Icons.Default.VolumeUp else Icons.Default.VolumeOff, null) },
                            onClick = { isMuted = !isMuted; showCardMenu = false })
                        DropdownMenuItem(text = { Text("انتخاب به‌عنوان صدای اصلی") },
                            leadingIcon = { Icon(Icons.Default.VolumeUp, null) },
                            onClick = { onChoosePrimaryAudio(); isMuted = false; showCardMenu = false })
                        DropdownMenuItem(text = { Text("ترکیب صدای چند شبکه") },
                            leadingIcon = { Icon(Icons.Default.GraphicEq, null) },
                            onClick = { onEnableAudioMix(); isMuted = false; showCardMenu = false })
                        DropdownMenuItem(text = { Text("ضبط همین شبکه (۶۰ دقیقه)") },
                            leadingIcon = { Icon(Icons.Default.FiberManualRecord, null, tint = Gold) },
                            onClick = {
                                val channel = selected; showCardMenu = false
                                if (channel == null) android.widget.Toast.makeText(context, "ابتدا یک شبکه انتخاب کنید.", android.widget.Toast.LENGTH_SHORT).show()
                                else runCatching {
                                    val intent = Intent(context, HlsRecorderService::class.java)
                                        .putExtra("name", channel.name).putExtra("url", channel.url).putExtra("duration", 60)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                                }.onFailure { android.widget.Toast.makeText(context, "شروع ضبط ممکن نشد: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
                            })
                        DropdownMenuItem(text = { Text("کیفیت پخش") },
                            leadingIcon = { Icon(Icons.Default.HighQuality, null) },
                            onClick = { showCardMenu = false; showQualityMenu = true })
                    }
                    if (audioMixMode) {
                        Text("صدا", color = SecondaryText, fontSize = if (compact) 8.sp else 10.sp)
                        Slider(value = slotVolume, onValueChange = onVolumeChange,
                            modifier = Modifier.width(if (compact) 54.dp else 90.dp), valueRange = 0f..1f)
                    }
                }
            }
        }
    }
    LaunchedEffect(audioMixMode, primaryAudioSlot, slotIndex, slotVolume, isMuted) {
        player.volume = when { isMuted -> 0f; audioMixMode -> slotVolume; primaryAudioSlot == slotIndex -> slotVolume; else -> 0f }
    }
    if (showQualityMenu) {
        AlertDialog(onDismissRequest = { showQualityMenu = false },
            title = { Text("کیفیت پخش • ${selected?.name ?: title}") },
            text = {
                Column {
                    listOf("خودکار" to Int.MAX_VALUE, "کم (حدود ۴۸۰p)" to 900_000,
                        "متوسط (حدود ۷۲۰p)" to 2_000_000, "بالا (حدود ۱۰۸۰p)" to 5_000_000).forEach { (label, bitrate) ->
                        TextButton(onClick = {
                            runCatching { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setMaxVideoBitrate(bitrate).build() }
                            showQualityMenu = false
                        }, modifier = Modifier.fillMaxWidth()) { Text(label, modifier = Modifier.fillMaxWidth()) }
                    }
                    Text("کیفیت‌های قابل انتخاب به نسخه‌های ارائه‌شده توسط منبع پخش بستگی دارد.", color = SecondaryText, fontSize = 11.sp)
                }
            }, confirmButton = { TextButton(onClick = { showQualityMenu = false }) { Text("بستن") } })
    }
    LaunchedEffect(selected?.url, selected?.httpHeaders) {
        if (selected == null) {
            player.stop()
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(selected.url))
            player.prepare()
            player.playWhenReady = true
        }
    }
    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("انتخاب شبکه برای $title") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("نام شبکه، کشور یا گروه") },
                        leadingIcon = { Icon(Icons.Default.Search, null) }
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(filteredChannels, key = { it.url }) { channel ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(channel.name)
                                        Text(listOf(channel.country, channel.groupTitle)
                                            .filter { it.isNotBlank() }.joinToString(" • "),
                                            color = MutedText, fontSize = 10.sp)
                                    }
                                },
                                onClick = { onSelect(channel); showPicker = false }
                            )
                        }
                        if (filteredChannels.isEmpty()) {
                            item { Text("شبکه‌ای با این عبارت پیدا نشد.",
                                color = SecondaryText, modifier = Modifier.padding(12.dp)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("بستن") } },
            dismissButton = {
                TextButton(onClick = { onSelect(null); showPicker = false }) { Text("پاک‌کردن") }
            }
        )
    }
}

@Composable
fun PilgrimagePage(savedChannels: List<Channel>, onPlay: (Channel) -> Unit, onAdd: (Channel) -> Unit) {
    var place by remember { mutableStateOf("مشهد مقدس") }
    var title by remember { mutableStateOf("") }
    var streamUrl by remember { mutableStateOf("") }
    var customPlace by remember { mutableStateOf("") }
    val defaultPlaces = listOf("مشهد مقدس", "کربلا", "نجف اشرف", "مکه مکرمه", "مدینه منوره", "سایر اماکن مذهبی")
    val savedPlaces = savedChannels.filter { it.country == "زیارت آنلاین" }.map { it.groupTitle }.filter { it.isNotBlank() }
    val places = (defaultPlaces + savedPlaces).distinct()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("زیارت آنلاین", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("مکان را انتخاب کن و یکی از پخش‌های رسمی آماده را اجرا کن؛ امکان افزودن مکان و لینک تازه نیز وجود دارد.",
            color = SecondaryText, fontSize = 12.sp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(places) { item ->
                FilterChip(selected = place == item, onClick = { place = item }, label = { Text(item) })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = customPlace, onValueChange = { customPlace = it },
                modifier = Modifier.weight(1f), singleLine = true, label = { Text("افزودن مکان جدید") })
            TextButton(onClick = {
                val clean = customPlace.trim()
                if (clean.isNotBlank() && clean !in places) place = clean
                customPlace = ""
            }) { Text("افزودن", color = Gold) }
        }
        val available = savedChannels.filter { it.country == "زیارت آنلاین" && it.groupTitle == place }
        if (available.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Icon(Icons.Default.Place, null, tint = Gold, modifier = Modifier.size(30.dp))
                    Text(
                        if (place == "مدینه منوره") "فعلاً پخش زندهٔ ۲۴ ساعتهٔ قابل‌تأیید برای مسجدالنبی در دسترس نیست."
                        else "هنوز لینک پخش زنده‌ای برای $place ثبت نشده است.",
                        color = TextMain, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (place == "مدینه منوره") "در آخرین بررسی، پخش ۲۴ ساعتهٔ سنت TV آفلاین گزارش شده بود؛ برای جلوگیری از نمایش پخش خراب، لینک غیرفعال اضافه نشده است."
                        else "نشانی پخش رسمی یا مجاز را در کادر زیر وارد کن.",
                        color = SecondaryText, fontSize = 12.sp
                    )
                }
            }
        } else {
            available.chunked(2).forEach { cameraRow ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    cameraRow.forEach { camera ->
                        Card(
                            modifier = Modifier.weight(1f).height(150.dp).clickable { onPlay(camera) },
                            colors = CardDefaults.cardColors(containerColor = Panel),
                            shape = RoundedCornerShape(18.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Gold.copy(alpha = .55f))
                        ) {
                            Box(Modifier.fillMaxSize().background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(Gold.copy(alpha = .16f), Panel, Background)
                                )
                            )) {
                                Column(
                                    Modifier.fillMaxSize().padding(11.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    Icon(Icons.Default.LiveTv, null, tint = Gold, modifier = Modifier.size(43.dp))
                                    Text(camera.name, color = TextMain, fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold, maxLines = 3,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.PlayCircle, null, tint = Gold, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("مشاهده پخش زنده", color = Gold, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (cameraRow.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("عنوان پخش (مثلاً حرم مطهر)") }, singleLine = true)
        OutlinedTextField(value = streamUrl, onValueChange = { streamUrl = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("لینک مستقیم پخش زنده") }, placeholder = { Text("https://…") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
        Button(onClick = {
            val cleanUrl = streamUrl.trim()
            if (title.isNotBlank() && (cleanUrl.startsWith("https://") || cleanUrl.startsWith("http://"))) {
                val directMedia = Regex("(?i)\\.(m3u8|mpd|mp4|ts)(?:\\?.*)?$").containsMatchIn(cleanUrl)
                onAdd(Channel(title.trim(), cleanUrl, "زیارت آنلاین", if (directMedia) "تلویزیون" else "وب", groupTitle = place))
                title = ""
                streamUrl = ""
            }
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold)) {
            Icon(Icons.Default.Add, null, tint = Color.Black)
            Spacer(Modifier.width(8.dp))
            Text("ذخیره لینک این مکان", color = Color.Black)
        }
        Text("توجه: دسترسی و پخش واقعی به معتبر بودن لینک و پشتیبانی قالب آن بستگی دارد.", color = MutedText, fontSize = 11.sp)
    }
}

private fun hashChildPin(pin: String): String =
    java.security.MessageDigest.getInstance("SHA-256")
        .digest(pin.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

@Composable
fun ChildLockPage(
    channels: List<Channel>,
    lockedUrls: Set<String>,
    currentPinHash: String,
    onBack: () -> Unit,
    onToggle: (Channel, Boolean, String) -> Boolean,
    onSavePin: (String, String) -> Boolean
) {
    var showPinEditor by remember { mutableStateOf(false) }
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf("") }
    var pendingLockChange by remember { mutableStateOf<Pair<Channel, Boolean>?>(null) }
    var accessPin by remember { mutableStateOf("") }
    var accessError by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = null)
            Text("بازگشت به تنظیمات")
        }
        Text("قفل کودک", color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("شبکه‌های قفل‌شده فقط پس از واردکردن رمز والد پخش می‌شوند. رمز برای تغییر این فهرست نیز لازم است.",
            color = SecondaryText, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (currentPinHash.isBlank()) "رمز والد هنوز تنظیم نشده است." else "رمز والد تنظیم شده است.",
                    color = if (currentPinHash.isBlank()) Color(0xFFFFCC80) else Gold, fontWeight = FontWeight.SemiBold)
                Button(onClick = { showPinEditor = true; oldPin = ""; newPin = ""; confirmPin = ""; pinError = "" },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                    Text(if (currentPinHash.isBlank()) "تنظیم رمز والد" else "تغییر رمز والد")
                }
            }
        }
        Text("شبکه‌ها و ایستگاه‌های قفل‌شده (${lockedUrls.size})", color = Gold, fontWeight = FontWeight.Bold)
        if (currentPinHash.isBlank()) {
            Text("ابتدا رمز والد را تنظیم کنید تا امکان قفل‌کردن شبکه‌ها فعال شود.", color = MutedText, fontSize = 12.sp)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(channels.distinctBy { it.url }, key = { it.url }) { channel ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(channel.name, color = TextMain, fontWeight = FontWeight.Medium)
                            Text("${channel.country} • ${channel.kind}", color = MutedText, fontSize = 10.sp)
                        }
                        Switch(
                            checked = channel.url in lockedUrls,
                            enabled = currentPinHash.isNotBlank(),
                            onCheckedChange = {
                                pendingLockChange = channel to it
                                accessPin = ""
                                accessError = ""
                            }
                        )
                    }
                }
            }
        }
    }
    if (pendingLockChange != null) {
        AlertDialog(
            onDismissRequest = { pendingLockChange = null },
            title = { Text("تأیید رمز والد", color = Gold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("برای تغییر وضعیت قفل این شبکه، رمز والد را وارد کنید.")
                    OutlinedTextField(accessPin, { accessPin = it.filter(Char::isDigit).take(8); accessError = "" },
                        label = { Text("رمز والد") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    if (accessError.isNotBlank()) Text(accessError, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val change = pendingLockChange
                    if (change != null && onToggle(change.first, change.second, accessPin)) pendingLockChange = null
                    else accessError = "رمز والد صحیح نیست."
                }) { Text("تأیید", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { pendingLockChange = null }) { Text("انصراف") } }
        )
    }
    if (showPinEditor) {
        AlertDialog(
            onDismissRequest = { showPinEditor = false },
            title = { Text(if (currentPinHash.isBlank()) "تنظیم رمز والد" else "تغییر رمز والد", color = Gold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (currentPinHash.isNotBlank()) OutlinedTextField(oldPin, { oldPin = it.filter(Char::isDigit).take(8) },
                        label = { Text("رمز فعلی") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    OutlinedTextField(newPin, { newPin = it.filter(Char::isDigit).take(8) },
                        label = { Text("رمز جدید (۴ تا ۸ رقم)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    OutlinedTextField(confirmPin, { confirmPin = it.filter(Char::isDigit).take(8) },
                        label = { Text("تکرار رمز جدید") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        newPin.length !in 4..8 -> pinError = "رمز باید بین ۴ تا ۸ رقم باشد."
                        newPin != confirmPin -> pinError = "تکرار رمز با رمز جدید یکسان نیست."
                        !onSavePin(oldPin, newPin) -> pinError = "رمز فعلی صحیح نیست."
                        else -> showPinEditor = false
                    }
                }) { Text("ذخیره رمز", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { showPinEditor = false }) { Text("انصراف") } }
        )
    }
}

@Composable
fun SettingsPage(weakInternetMode: Boolean, onWeakInternetModeChange: (Boolean) -> Unit,
                 appLanguage: String, onAppLanguageChange: (String) -> Unit,
                 themeMode: String, onThemeModeChange: (String) -> Unit, onChildLock: () -> Unit,
                 fontScale: Float, onFontScaleChange: (Float) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("salar_tv", 0) }
    var confirmDelete by remember { mutableStateOf(prefs.getBoolean("confirm_before_delete", true)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("زبان برنامه", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        val languageOptions = listOf(
            "fa" to "فارسی", "en" to "English", "ar" to "العربية",
            "tr" to "Türkçe", "ku" to "کوردی"
        )
        var languageMenuExpanded by remember { mutableStateOf(false) }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("زبان دلخواه", color = TextMain, fontWeight = FontWeight.SemiBold)
                Box {
                    OutlinedButton(onClick = { languageMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(languageOptions.firstOrNull { it.first == appLanguage }?.second ?: "فارسی",
                            modifier = Modifier.weight(1f), color = TextMain)
                        Icon(Icons.Default.ArrowDropDown, null, tint = Gold)
                    }
                    DropdownMenu(expanded = languageMenuExpanded, onDismissRequest = { languageMenuExpanded = false }) {
                        languageOptions.forEach { (code, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = { if (appLanguage == code) Icon(Icons.Default.Check, null, tint = Gold) },
                                onClick = { onAppLanguageChange(code); languageMenuExpanded = false }
                            )
                        }
                    }
                }
                Text("انتخاب زبان ذخیره می‌شود. ترجمه کامل همه صفحه‌ها و چینش راست‌به‌چپ/چپ‌به‌راست باید در مرحله بومی‌سازی جداگانه تکمیل شود.",
                    color = SecondaryText, fontSize = 10.sp)
            }
        }
        Divider(color = Gold.copy(alpha = 0.3f))
        Text("اتصال اینترنت", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("اتصال اینترنت ضعیف", color = TextMain, fontWeight = FontWeight.SemiBold)
                        Text("برای اینترنت ناپایدار روشن کنید؛ پلیر کیفیت تطبیقی را به حداکثر حدود ۷۰۰ کیلوبیت‌برثانیه محدود می‌کند و بافر ذخیره‌شدهٔ بیشتری نگه می‌دارد.", color = SecondaryText, fontSize = 11.sp)
                    }
                    Switch(checked = weakInternetMode, onCheckedChange = onWeakInternetModeChange)
                }
                Text("این گزینه فقط در شبکه‌هایی که چند کیفیت واقعی ارائه می‌کنند می‌تواند کیفیت را پایین‌تر انتخاب کند؛ لینک تک‌کیفیتی را به چندکیفیتی تبدیل نمی‌کند.", color = MutedText, fontSize = 10.sp)
            }
        }
        Divider(color = Gold.copy(alpha = 0.3f))
        Text("ظاهر و شخصی‌سازی", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("حالت نمایش", color = TextMain, fontWeight = FontWeight.SemiBold)
        listOf("dark" to "مشکی و طلایی براق", "light" to "روشن", "system" to "هماهنگ با دستگاه").forEach { (value, label) ->
            Card(Modifier.fillMaxWidth().clickable { onThemeModeChange(value) },
                colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(when (value) { "dark" -> Icons.Default.DarkMode; "light" -> Icons.Default.LightMode; else -> Icons.Default.SettingsSuggest }, null, tint = Gold)
                    Spacer(Modifier.width(12.dp))
                    Text(label, color = TextMain, modifier = Modifier.weight(1f))
                    RadioButton(selected = themeMode == value, onClick = { onThemeModeChange(value) })
                }
            }
        }
        Divider(color = Gold.copy(alpha = 0.3f))
        Text("تم‌های رنگی اختصاصی", color = TextMain, fontWeight = FontWeight.SemiBold)
        Text("بدون تغییر حالت روشن و تاریک؛ هر تم ظاهر و رنگ تأکیدی مستقل دارد.", color = SecondaryText, fontSize = 11.sp)
        data class ThemeChoice(val id: String, val title: String, val colors: List<Color>)
        val colorThemes = listOf(
            ThemeChoice("gold_gloss", "مشکی و طلایی براق", listOf(Color(0xFFFFD76A), Color(0xFF050505), Color(0xFF5A4218))),
            ThemeChoice("silver_gloss", "مشکی و نقره‌ای براق", listOf(Color(0xFFE4EDF7), Color(0xFF080B10), Color(0xFF657386))),
            ThemeChoice("ocean", "اقیانوسی", listOf(Color(0xFF48C8FF), Color(0xFF071827), Color(0xFF102B40))),
            ThemeChoice("emerald", "زمردی", listOf(Color(0xFF45D6A0), Color(0xFF071B17), Color(0xFF102B24))),
            ThemeChoice("purple", "بنفش کهکشانی", listOf(Color(0xFFB99AFF), Color(0xFF130D22), Color(0xFF251936))),
            ThemeChoice("ruby", "یاقوتی", listOf(Color(0xFFFF718B), Color(0xFF200D15), Color(0xFF351923))),
            ThemeChoice("sunset", "غروب آفتاب", listOf(Color(0xFFFFA45B), Color(0xFF21130D), Color(0xFF382216))),
            ThemeChoice("graphite", "گرافیتی", listOf(Color(0xFFB7C3D0), Color(0xFF101419), Color(0xFF202832))),
            ThemeChoice("rainbow", "رنگین‌کمان", listOf(Color(0xFF64D8FF), Color(0xFF090D18), Color(0xFF151B2B)))
        )
        colorThemes.chunked(2).forEach { rowThemes ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                rowThemes.forEach { choice ->
                    Card(Modifier.weight(1f).clickable { onThemeModeChange(choice.id) },
                        colors = CardDefaults.cardColors(containerColor = choice.colors[1]),
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (themeMode == choice.id) 2.dp else 1.dp,
                            if (themeMode == choice.id) choice.colors[0] else choice.colors[2]
                        )) {
                        Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                choice.colors.forEach { swatch ->
                                    Box(Modifier.weight(1f).height(20.dp)
                                        .background(swatch, RoundedCornerShape(6.dp)))
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(choice.title, color = if (choice.id == "light") Color(0xFF20232A) else Color(0xFFF5F5F5), fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                if (themeMode == choice.id) Icon(Icons.Default.CheckCircle, null,
                                    tint = choice.colors[0], modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (rowThemes.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Divider(color = Gold.copy(alpha = 0.3f))
        Text("اندازه قلم برنامه: " + (fontScale * 100).toInt() + "%", color = Gold, fontWeight = FontWeight.Bold)
        Slider(value = fontScale, onValueChange = onFontScaleChange, valueRange = 0.85f..1.3f, steps = 8)
        Text("پیش‌نمایش اندازه نوشته", color = TextMain, fontSize = 16.sp)
        Divider(color = Gold.copy(alpha = 0.3f))
        Text("امنیت و ورود", color = Gold, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, null, tint = Gold)
                    Spacer(Modifier.width(10.dp))
                    Text("حفاظت و حریم خصوصی", color = TextMain, fontWeight = FontWeight.Bold)
                }
                Text("برای محدودکردن پخش شبکه‌های انتخابی، قفل کودک را تنظیم کنید.",
                    color = SecondaryText, fontSize = 12.sp)
                Button(onClick = onChildLock, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                    Icon(Icons.Default.Security, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("مدیریت قفل کودک")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("تأیید پیش از حذف شبکه", color = TextMain, modifier = Modifier.weight(1f))
                    Switch(checked = confirmDelete, onCheckedChange = {
                        confirmDelete = it
                        prefs.edit().putBoolean("confirm_before_delete", it).apply()
                    })
                }
            }
        }
        Text("تم و اندازه قلم در دستگاه ذخیره می‌شوند.", color = MutedText, fontSize = 11.sp)
    }
}

@Composable
fun LiveDubbingPage() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("salar_tv", 0) }
    var subtitleEnabled by remember { mutableStateOf(prefs.getBoolean("live_subtitle_enabled", true)) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("live_dubbing_enabled", true)) }
    var keepOriginal by remember { mutableStateOf(prefs.getBoolean("live_dubbing_original", true)) }
    var voice by remember { mutableStateOf(if (prefs.getString("live_dubbing_voice", "زیر") == "بم" || prefs.getString("live_dubbing_voice", "") == "مرد") "بم" else "زیر") }
    var volume by remember { mutableFloatStateOf(prefs.getFloat("live_dubbing_volume", 1f)) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("مترجم و دوبلور هوشمند زنده", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("وضعیت موتور هوش مصنوعی", color = Gold, fontWeight = FontWeight.Bold)
                Text("ترجمهٔ زیرنویس به فارسی فعال است. هنگام پخش، برنامه اولین زیرنویس متنیِ قابل‌استفادهٔ شبکه را خودکار انتخاب و ترجمه می‌کند.",
                    color = Color(0xFFFFCC80), fontSize = 12.sp)
                Text("برای دوبلهٔ صوتی، دوبلهٔ هوشمند را روشن کنید. خروجی از موتور گفتار فارسی نصب‌شده در گوشی ساخته می‌شود؛ گزینه‌های زیر و بم فقط زیر و بمی صدا را تغییر می‌دهند و جنسیت صدا به موتور دستگاه بستگی دارد.",
                    color = SecondaryText, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("زیرنویس هوشمند فارسی", color = TextMain)
                Text("پیش‌فرض روشن؛ انتخاب خودکار زیرنویس متنی و ترجمه به فارسی", color = MutedText, fontSize = 11.sp)
            }
            Switch(checked = subtitleEnabled, onCheckedChange = {
                subtitleEnabled = it
                prefs.edit().putBoolean("live_subtitle_enabled", it).apply()
            })
        }
        Divider(color = Gold.copy(alpha = 0.25f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("دوبله هوشمند فارسی", color = TextMain)
                Text("ترجمه صوتی؛ قابل استفاده مستقل یا همراه زیرنویس", color = MutedText, fontSize = 11.sp)
            }
            Switch(checked = enabled, onCheckedChange = {
                enabled = it
                prefs.edit().putBoolean("live_dubbing_enabled", it).apply()
            })
        }
        Text("زیر و بمی صدای دوبله", color = Gold, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("زیر", "بم").forEach { option ->
                FilterChip(selected = voice == option, onClick = {
                    voice = option
                    prefs.edit().putString("live_dubbing_voice", option).apply()
                }, label = { Text(option) })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("حفظ صدای اصلی شبکه", color = TextMain)
                Text("در حالت خاموش، صدای اصلی هنگام دوبله به ۲۵٪ کاهش می‌یابد؛ کاملاً قطع نمی‌شود تا تشخیص گفتار مختل نشود.", color = MutedText, fontSize = 11.sp)
            }
            Switch(checked = keepOriginal, onCheckedChange = {
                keepOriginal = it
                prefs.edit().putBoolean("live_dubbing_original", it).apply()
            })
        }
        Text("بلندی صدای دوبله: ${(volume * 100).toInt()}٪", color = Gold, fontSize = 12.sp)
        Slider(value = volume, onValueChange = {
            volume = it
            prefs.edit().putFloat("live_dubbing_volume", it).apply()
        }, valueRange = 0f..1f)
        Text("زبان‌های ورودی موردنظر: انگلیسی، ترکی استانبولی، ترکی آذربایجانی و عبری؛ خروجی فارسی.",
            color = SecondaryText, fontSize = 12.sp)
    }
}

@Composable
fun RecordingsPage(files: List<File>, onPlay: (File) -> Unit, onDelete: (File) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("فایل‌های ضبط‌شده", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("برای پخش هر فایل، دکمه اجرا را بزنید.", color = SecondaryText, fontSize = 12.sp)
        if (files.isEmpty()) Text("هنوز فایلی ضبط نشده است.", color = SecondaryText)
        files.forEach { file ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(file.name, color = TextMain, fontSize = 12.sp)
                        Text("${file.length() / 1_048_576} مگابایت", color = MutedText, fontSize = 11.sp)
                    }
                    IconButton(onClick = { onPlay(file) }) {
                        Icon(Icons.Default.PlayArrow, "پخش فایل ضبط‌شده", tint = Gold)
                    }
                    IconButton(onClick = { onDelete(file) }) {
                        Icon(Icons.Default.Delete, "حذف فایل", tint = Color(0xFFE57373))
                    }
                }
            }
        }
    }
}

@Composable
fun MoreButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable { action() }, colors = CardDefaults.cardColors(containerColor = Panel)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Gold); Spacer(Modifier.width(12.dp)); Text(label, color = TextMain)
        }
    }
}

@Composable
fun AboutPage() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Default.Tv, null, tint = Gold, modifier = Modifier.size(64.dp))
        Text("SALAR TV", color = Gold, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Text("سازنده و مالک: سید سالار موسوی ملکی", color = TextMain)
        Text("ایمیل: Salar.m041@gmail.com", color = SecondaryText)
        Text("اینستاگرام: Salar_mousavi_41", color = SecondaryText)
        Text("نسخه 1.3.0", color = MutedText)
    }
}


private fun provinceForChannel(channel: Channel): String {
    val name = channel.name.replace('ي', 'ی').replace('ك', 'ک')
    // Prefer the province explicitly supplied in playlist labels, then use
    // a maintained mapping for provincial stations whose title omits it.
    Regex("\\(([^)]+)\\)").find(name)?.groupValues?.getOrNull(1)?.trim()
        ?.takeIf { it.isNotBlank() }?.let { return it }
    return when {
        "آبادان" in name || "خوزستان" in name -> "خوزستان"
        "افلاک" in name || "لرستان" in name -> "لرستان"
        "آفتاب" in name || "مرکزی" in name -> "مرکزی"
        "البرز" in name -> "البرز"
        "اترک" in name || "خراسان شمالی" in name -> "خراسان شمالی"
        "باران" in name || "گیلان" in name -> "گیلان"
        "بوشهر" in name -> "بوشهر"
        "دنا" in name || "کهگیلویه" in name || "بویراحمد" in name -> "کهگیلویه و بویراحمد"
        "اشراق" in name || "زنجان" in name -> "زنجان"
        "فارس" in name -> "فارس"
        "همدان" in name -> "همدان"
        "هامون" in name || "مکران" in name || "سیستان" in name || "بلوچستان" in name -> "سیستان و بلوچستان"
        "ایلام" in name -> "ایلام"
        "اصفهان" in name -> "اصفهان"
        "جهانبین" in name || "چهارمحال" in name || "بختیاری" in name -> "چهارمحال و بختیاری"
        "کرمان" in name -> "کرمان"
        "کیش" in name || "خلیج فارس" in name || "هرمزگان" in name -> "هرمزگان"
        "خاوران" in name || "خراسان جنوبی" in name -> "خراسان جنوبی"
        "خراسان رضوی" in name || "سبز" in name -> "خراسان رضوی"
        "کردستان" in name -> "کردستان"
        "مهاباد" in name || "آذربایجان غربی" in name -> "آذربایجان غربی"
        "نور" in name || "تبرستان" in name || "مازندران" in name -> "مازندران"
        "قزوین" in name -> "قزوین"
        "سبلان" in name || "اردبیل" in name -> "اردبیل"
        "سمنان" in name -> "سمنان"
        "سهند" in name || "آذربایجان شرقی" in name -> "آذربایجان شرقی"
        "تابان" in name || "یزد" in name -> "یزد"
        "زاگرس" in name || "کرمانشاه" in name -> "کرمانشاه"
        "شبکه تهران" in name || name == "تهران" -> "تهران"
        else -> "استان نامشخص"
    }
}

private fun categoryForChannel(channel: Channel): String {
    if (channel.kind == "رادیو") return "رادیو"
    val value = (channel.name + " " + channel.country + " " + channel.groupTitle).lowercase()
    val group = channel.groupTitle.lowercase()
        .replace('ي', 'ی').replace('ك', 'ک')
    // Official IRIB structure takes precedence over genre keywords:
    // national, provincial and international networks must not be mixed
    // into generic news/sports/entertainment sections.
    if (listOf("شبکه‌های استانی", "شبکه های استانی", "استانی").any { it in group }) return "شبکه‌های استانی"
    if (listOf("شبکه‌های سراسری", "شبکه های سراسری", "سراسری").any { it in group }) return "شبکه‌های سراسری"
    if (listOf("برون‌مرزی", "برون مرزی", "بین‌الملل", "بین الملل").any { it in group }) return "شبکه‌های برون‌مرزی"
    val nationalNames = listOf(
        "شبکه یک", "شبکه ۱", "شبکه دو", "شبکه ۲", "شبکه سه", "شبکه ۳",
        "شبکه چهار", "شبکه ۴", "شبکه پنج", "شبکه ۵", "شبکه خبر",
        "شبکه آموزش", "شبکه قرآن", "شبکه ورزش", "شبکه مستند", "شبکه سلامت",
        "شبکه افق", "شبکه نسیم", "شبکه تماشا", "شبکه نمایش", "شبکه امید",
        "شبکه کودک", "شبکه پویا", "شبکه نهال", "فراتر", "شبکه فراتر", "faratar",
        "خبر ۲", "خبر دو", "irinn 2", "جام جم ۱", "جام جم ۲", "جام جم یک", "جام جم دو",
        "jame jam 1", "jame jam 2", "jamejam1", "jamejam2",
        "irib tv1", "irib tv2", "irib tv3", "irib tv4", "irib tv5"
    )
    if (nationalNames.any { it in value }) return "شبکه‌های سراسری"
    return when {
        listOf("خبر", "news", "haber", "bbc", "cnn", "irinn", "voa persian", "congress tv", "revolution tv").any { it in value } -> "خبری"
        listOf("ورزش", "sport", "sports", "varzesh", "trt spor", "persiana fight").any { it in value } -> "ورزشی"
        listOf("کودک", "پویا", "نهال", "kids", "cocuk", "çocuk", "cartoon", "persiana junior").any { it in value } -> "کودک"
        listOf("مستند", "documentary", "belgesel", "persiana docs", "persiana travel").any { it in value } -> "مستند و سفر"
        listOf("فیلم", "سریال", "تماشا", "film", "movie", "dizi", "persiana cinema", "persiana series").any { it in value } -> "فیلم و سریال"
        listOf("موسیقی", "music", "muzik", "müzik", "persiana folk", "persiana vibe", "persiana nostalgia").any { it in value } -> "موسیقی"
        listOf("آموزش", "آموزشی", "edu", "education").any { it in value } -> "آموزشی"
        listOf("سلامت", "health", "saglik", "sağlık", "persiana medical").any { it in value } -> "سلامت"
        listOf("قرآن", "معارف", "quran", "religion").any { it in value } -> "دینی و فرهنگی"
        "persiana comedy" in value -> "سرگرمی"
        channel.country == "ایران" -> "سایر شبکه‌های داخلی"
        else -> "عمومی"
    }
}

private fun sectionSortOrder(title: String): Int = when {
    "شبکه‌های سراسری" in title -> 0
    "استانی /" in title || "شبکه‌های استانی" in title -> 1
    "شبکه‌های برون‌مرزی" in title -> 2
    "سایر شبکه‌های داخلی" in title -> 3
    title.endsWith("/ رادیو") -> 4
    else -> 10
}

private fun channelSortOrder(channel: Channel): Int {
    if (categoryForChannel(channel) == "شبکه‌های سراسری") {
        val name = channel.name.replace('ي', 'ی').replace('ك', 'ک')
        val nationalOrder = listOf(
            "شبکه یک", "شبکه دو", "شبکه سه", "شبکه چهار", "شبکه پنج",
            "شبکه آموزش", "شبکه قرآن", "شبکه خبر", "شبکه ورزش", "شبکه مستند",
            "شبکه سلامت", "شبکه افق", "شبکه نسیم", "شبکه تماشا", "شبکه نمایش",
            "شبکه امید", "شبکه کودک", "شبکه پویا", "شبکه نهال", "فراتر", "خبر ۲", "جام جم ۱", "جام جم ۲"
        )
        val index = nationalOrder.indexOfFirst { name.contains(it, ignoreCase = true) }
        return if (index >= 0) index else 100
    }
    return 1000
}

private fun toggleFavorite(list: MutableList<Channel>, channel: Channel, save: () -> Unit) {
    val i = list.indexOfFirst { it.url == channel.url }
    if (i >= 0) list[i] = list[i].copy(favorite = !list[i].favorite)
    save()
}

private fun parseM3u(text: String): List<Channel> {
    val result = mutableListOf<Channel>()
    var title = "شبکه بدون نام"
    var country = "سایر"
    var kind = "تلویزیون"
    var logoUrl = ""
    var groupTitle = ""
    var vpnRequired = false
    var httpHeaders = mutableMapOf<String, String>()
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        if (line.startsWith("#EXTINF", true)) {
            title = line.substringAfter(",", "شبکه بدون نام").trim().ifBlank { "شبکه بدون نام" }
            logoUrl = Regex("tvg-logo=\\\"([^\\\"]*)\\\"", RegexOption.IGNORE_CASE)
                .find(line)?.groupValues?.getOrNull(1).orEmpty()
            val lower = line.lowercase()
            groupTitle = Regex("group-title=\\\"([^\\\"]*)\\\"", RegexOption.IGNORE_CASE)
                .find(line)?.groupValues?.getOrNull(1).orEmpty()
            val group = groupTitle.lowercase()
            val meta = "$lower $group"
            vpnRequired = Regex("""vpn-required\s*=\s*["']?(true|1|yes)["']?""", RegexOption.IGNORE_CASE)
                .containsMatchIn(line)
            httpHeaders = mutableMapOf()
            country = when {
                "زبان کردی" in group -> "زبان کردی"
                "زبان روسی" in group -> "زبان روسی"
                "زبان فرانسوی" in group -> "زبان فرانسوی"
                "زبان آلمانی" in group -> "زبان آلمانی"
                "زبان انگلیسی" in group -> "زبان انگلیسی"
                "آمریکا" in meta || "united states" in meta || "usa" in meta || "us/" in meta -> "آمریکا"
                "روسیه" in meta || "russia" in meta || "ru/" in meta -> "روسیه"
                "فرانسه" in meta || "france" in meta || "fr/" in meta -> "فرانسه"
                "آلمان" in meta || "germany" in meta || "de/" in meta -> "آلمان"
                "ماهواره" in meta || "satellite" in meta || "خارج از ایران" in meta || "فارسی‌زبان خارج" in meta || "فارسی زبان خارج" in meta -> "ایران"
                "azerbaijan" in meta || "azərbaycan" in meta || "آذربایجان" in meta || "az/" in meta -> "آذربایجان"
                "turkey" in meta || "turkiye" in meta || "türkiye" in meta || "ترکیه" in meta || "tr/" in meta -> "ترکیه"
                "صداوسیما" in meta || "صدا و سیما" in meta ||
                    "شبکه‌های استانی" in meta || "شبکه های استانی" in meta ||
                    "شبکه‌های سراسری" in meta || "شبکه های سراسری" in meta ||
                    "شبکه‌های برون‌مرزی" in meta || "شبکه های برون مرزی" in meta ||
                    "irib" in meta || "iran" in meta || "ایران" in meta || "ir/" in meta -> "ایران"
                "saudi" in meta || "عربستان" in meta || "sa/" in meta -> "عربستان"
                "uae" in meta || "emirates" in meta || "امارات" in meta || "ae/" in meta -> "امارات"
                "qatar" in meta || "قطر" in meta || "qa/" in meta -> "قطر"
                "kuwait" in meta || "کویت" in meta || "kw/" in meta -> "کویت"
                "bahrain" in meta || "بحرین" in meta || "bh/" in meta -> "بحرین"
                "oman" in meta || "عمان" in meta || "om/" in meta -> "عمان"
                "iraq" in meta || "عراق" in meta || "iq/" in meta -> "عراق"
                "jordan" in meta || "اردن" in meta || "jo/" in meta -> "اردن"
                "lebanon" in meta || "لبنان" in meta || "lb/" in meta -> "لبنان"
                "syria" in meta || "سوریه" in meta || "sy/" in meta -> "سوریه"
                "palestine" in meta || "فلسطین" in meta || "ps/" in meta -> "فلسطین"
                "egypt" in meta || "مصر" in meta || "eg/" in meta -> "مصر"
                "morocco" in meta || "مراکش" in meta || "ma/" in meta -> "مراکش"
                "algeria" in meta || "الجزایر" in meta || "dz/" in meta -> "الجزایر"
                "tunisia" in meta || "تونس" in meta || "tn/" in meta -> "تونس"
                "libya" in meta || "لیبی" in meta || "ly/" in meta -> "لیبی"
                "yemen" in meta || "یمن" in meta || "ye/" in meta -> "یمن"
                "sudan" in meta || "سودان" in meta || "sd/" in meta -> "سودان"
                "israel" in meta || "اسرائیل" in meta || "il/" in meta -> "اسرائیل"
                else -> "سایر"
            }
            kind = if ("radio" in meta || "رادیو" in meta) "رادیو" else "تلویزیون"
        } else if (line.startsWith("#EXTVLCOPT:", true)) {
            val option = line.substringAfter(":", "")
            val optionName = option.substringBefore("=").trim().lowercase(Locale.ROOT)
            val optionValue = option.substringAfter("=", "").trim()
            when (optionName) {
                "http-referrer" -> httpHeaders["Referer"] = optionValue
                "http-user-agent" -> httpHeaders["User-Agent"] = optionValue
                "http-header" -> {
                    val headerName = optionValue.substringBefore(":").trim()
                    val headerValue = optionValue.substringAfter(":", "").trim()
                    if (headerName.isNotBlank() && headerValue.isNotBlank()) httpHeaders[headerName] = headerValue
                }
            }
        } else if (line.startsWith("http://") || line.startsWith("https://")) {
            result.add(Channel(title, line, country, kind, logoUrl = logoUrl, groupTitle = groupTitle,
                vpnRequired = vpnRequired, httpHeaders = httpHeaders.toMap()))
            title = "شبکه بدون نام"; country = "سایر"; kind = "تلویزیون"; logoUrl = ""; groupTitle = ""; vpnRequired = false; httpHeaders = mutableMapOf()
        }
    }
    return result.distinctBy { it.url }
}


private fun radioCategory(channel: Channel): String {
    val group = channel.groupTitle.lowercase()
        .replace('ي', 'ی').replace('ك', 'ک')
    val name = channel.name.lowercase()
        .replace('ي', 'ی').replace('ك', 'ک')
    // Trust explicit playlist grouping first; this prevents national Radio Tehran
    // from being misclassified as a provincial station merely by its name.
    return when {
        listOf("شبکه‌های استانی", "شبکه های استانی", "رادیوهای استانی", "استانی /")
            .any { it in group } -> "استانی"
        listOf("شبکه‌های سراسری", "شبکه های سراسری", "رادیوهای سراسری")
            .any { it in group } -> "سراسری"
        listOf("خارج از ایران", "بین‌المللی", "بین المللی", "international",
            "iran international", "فارسی‌زبان خارج", "فارسی زبان خارج")
            .any { it in group || it in name } -> "بین‌المللی"
        // Name-based provincial detection is only a fallback for uncategorized entries.
        listOf("تبریز", "آذربایجان شرقی", "ارومیه", "آذربایجان غربی", "اردبیل",
            "اصفهان", "البرز", "ایلام", "بوشهر", "چهارمحال", "بختیاری",
            "خراسان", "خوزستان", "زنجان", "سمنان", "سیستان", "بلوچستان", "فارس",
            "قزوین", "قم", "کردستان", "کرمان", "کرمانشاه", "کهگیلویه", "گلستان",
            "گیلان", "لرستان", "مازندران", "مرکزی", "هرمزگان", "همدان", "یزد", "باران")
            .any { it in name } -> "استانی"
        else -> "سراسری"
    }
}

@Composable
fun RadioChannelsPage(
    channels: List<Channel>,
    onSelect: (Channel) -> Unit,
    onFavorite: (Channel) -> Unit,
    onEdit: (Channel) -> Unit,
    onDelete: (Channel) -> Unit,
    onRefresh: () -> Unit,
    isRefreshing: Boolean,
    lastRefresh: String,
    backgroundRadioEnabled: Boolean,
    onBackgroundRadioEnabledChange: (Boolean) -> Unit,
    onMove: (Channel, Channel) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("سراسری") }
    val categories = listOf("سراسری", "استانی", "بین‌المللی")
    val counts = categories.associateWith { category -> channels.count { radioCategory(it) == category } }
    // A non-empty search spans all three categories; otherwise the selected tab is applied.
    val filtered = channels.filter { channel ->
        (query.isNotBlank() || radioCategory(channel) == selectedCategory) &&
            (channel.name.contains(query, ignoreCase = true) ||
                channel.groupTitle.contains(query, ignoreCase = true))
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("رادیو زنده", color = TextMain, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                Text("${filtered.size} ایستگاه رادیویی • پخش زنده", color = SecondaryText, fontSize = 11.sp)
            }
            Surface(shape = RoundedCornerShape(16.dp), color = Panel) {
                Icon(Icons.Default.GraphicEq, null, tint = Gold, modifier = Modifier.padding(12.dp).size(28.dp))
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("پخش رادیو در پس‌زمینه", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("با روشن‌کردن این گزینه، هنگام خروج از صفحه رادیو صدا ادامه می‌یابد.",
                        color = SecondaryText, fontSize = 10.sp)
                }
                Switch(checked = backgroundRadioEnabled, onCheckedChange = onBackgroundRadioEnabledChange)
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text("جست‌وجوی همه ایستگاه‌های رادیویی") }
        )
        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            categories.forEach { category ->
                val active = selectedCategory == category
                Surface(
                    modifier = Modifier.weight(1f).clickable { selectedCategory = category; query = "" },
                    color = if (active && query.isBlank()) Gold else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(category, color = if (active && query.isBlank()) Background else SecondaryText,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text((counts[category] ?: 0).toString() + " ایستگاه",
                            color = if (active && query.isBlank()) Background.copy(alpha = .8f) else MutedText,
                            fontSize = 9.sp)
                    }
                }
            }
        }
        if (query.isNotBlank()) {
            Text("نتایج جست‌وجو در همه دسته‌ها", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Button(onClick = onRefresh, enabled = !isRefreshing, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
            if (isRefreshing) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
            else Icon(Icons.Default.Sync, null)
            Spacer(Modifier.width(8.dp))
            Text(if (isRefreshing) "در حال دریافت فهرست..." else "بروزرسانی شبکه‌های رادیویی")
        }
        if (lastRefresh.isNotBlank()) Text("آخرین بروزرسانی موفق: $lastRefresh", color = MutedText, fontSize = 10.sp)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(filtered, key = { it.url }) { channel ->
                var dragDistance by remember(channel.url) { mutableFloatStateOf(0f) }
                val density = LocalDensity.current
                Card(
                    modifier = Modifier.pointerInput(channel.url, filtered.map { it.url }) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragDistance = 0f },
                            onDragCancel = { dragDistance = 0f },
                            onDragEnd = { dragDistance = 0f },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragDistance += dragAmount.y
                                val threshold = with(density) { 64.dp.toPx() }
                                if (kotlin.math.abs(dragDistance) >= threshold) {
                                    val currentIndex = filtered.indexOfFirst { it.url == channel.url }
                                    val direction = if (dragDistance > 0f) 1 else -1
                                    val targetIndex = currentIndex + direction
                                    if (currentIndex >= 0 && targetIndex in filtered.indices) {
                                        onMove(filtered[currentIndex], filtered[targetIndex])
                                    }
                                    dragDistance = 0f
                                }
                            }
                        )
                    },
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(17.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Gold.copy(alpha = 0.22f))
                ) {
                    Row(Modifier.fillMaxWidth().clickable { onSelect(channel) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(54.dp).background(
                            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Gold.copy(alpha = 0.35f), Color(0xFF202B3A))),
                            RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                            ChannelLogo(channel.logoUrl, "رادیو", 36.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(channel.name, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(channel.groupTitle.ifBlank { radioCategory(channel) }, color = SecondaryText, fontSize = 10.sp)
                        }
                        Icon(Icons.Default.DragHandle, null, tint = MutedText, modifier = Modifier.padding(horizontal = 5.dp))
                        IconButton(onClick = { onFavorite(channel) }) {
                            Icon(if (channel.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                null, tint = if (channel.favorite) Gold else MutedText)
                        }
                        IconButton(onClick = { onSelect(channel) }) {
                            Icon(Icons.Default.PlayCircleFilled, null, tint = Gold, modifier = Modifier.size(32.dp))
                        }
                    }
                }
            }
            if (filtered.isEmpty()) item {
                Text("ایستگاهی در این دسته پیدا نشد؛ فهرست را بروزرسانی یا منبعی اضافه کنید.", color = SecondaryText)
            }
        }
    }
}