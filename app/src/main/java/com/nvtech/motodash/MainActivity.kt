package com.nvtech.motodash

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread

data class PlaceSuggestion(val label: String, val lat: Double, val lon: Double)
data class AppEntry(val label: String, val packageName: String, val icon: Drawable)

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var layoutDashboard: LinearLayout
    private lateinit var layoutSetup: ScrollView
    private lateinit var layoutAppsDrawer: LinearLayout
    private lateinit var layoutRouteBar: LinearLayout
    private lateinit var layoutTripStats: LinearLayout
    private lateinit var layoutSpeedLimitSign: LinearLayout

    private lateinit var tvGreeting: TextView
    private lateinit var tvVehicleInfo: TextView
    private lateinit var tvSetupTitle: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvSpeedUnit: TextView
    private lateinit var tvSpeedLimit: TextView
    private lateinit var tvGpsStatus: TextView
    private lateinit var tvBattery: TextView
    private lateinit var tvWeather: TextView
    private lateinit var tvRoadName: TextView
    private lateinit var tvTripKm: TextView
    private lateinit var tvMaxSpeed: TextView
    private lateinit var tvAltitude: TextView
    private lateinit var tvRouteInfo: TextView

    private lateinit var ivAlbumArt: ImageView
    private lateinit var tvSongTitle: TextView
    private lateinit var tvSongArtist: TextView

    private lateinit var etName: EditText
    private lateinit var etVehicle: EditText
    private lateinit var etPlate: EditText
    private lateinit var etDestination: EditText
    private lateinit var lvSuggestions: ListView
    private lateinit var gvApps: GridView
    private lateinit var btnSearchRoute: Button
    private lateinit var btnClearRoute: Button
    private lateinit var btnStartNavigation: Button
    private lateinit var btnSaveProfile: Button
    private lateinit var btnUnitToggle: Button
    private lateinit var btnLimitToggle: Button

    private lateinit var mapView: MapView
    private var mapLibreMap: MapLibreMap? = null
    private var routeSource: GeoJsonSource? = null
    private var currentRouteBounds: LatLngBounds? = null
    private lateinit var locationManager: LocationManager
    private lateinit var audioManager: AudioManager

    private var lastLocation: Location? = null
    private var isNavigating: Boolean = false
    private var tripDistanceMeters: Double = 0.0
    private var maxSpeedKmh: Int = 0
    private var lastWeatherFetchMs: Long = 0L
    private var lastRoadFetchMs: Long = 0L
    private var lastSpeedLimitFetchMs: Long = 0L
    private var installedApps: List<AppEntry> = emptyList()

    private var accentColorHex: String = "#FF2E2E"
    private var mapStyleUrl: String = "https://tiles.openfreemap.org/styles/liberty"
    private var useMph: Boolean = false
    private var defaultSpeedLimitKmh: Int = 90
    private var activeRoadLimitKmh: Int = 90

    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRunnable: Runnable? = null
    private var currentSuggestions: List<PlaceSuggestion> = emptyList()

    private val prefsName = "MotoDashPrefs"
    private val reqLocationCode = 1001
    private val routeSourceId = "route-source"
    private val routeLayerId = "route-layer"

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) {
                val pct = (level * 100) / scale
                tvBattery.text = "$pct%"
                tvBattery.setTextColor(
                    when {
                        pct <= 20 -> Color.parseColor("#FF2E2E")
                        pct <= 40 -> Color.parseColor("#FFA500")
                        else -> Color.parseColor("#1DB954")
                    }
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        MapLibre.getInstance(this)
        setContentView(R.layout.activity_main)
        enableFullScreen()

        layoutDashboard = findViewById(R.id.layoutDashboard)
        layoutSetup = findViewById(R.id.layoutSetup)
        layoutAppsDrawer = findViewById(R.id.layoutAppsDrawer)
        layoutRouteBar = findViewById(R.id.layoutRouteBar)
        layoutTripStats = findViewById(R.id.layoutTripStats)
        layoutSpeedLimitSign = findViewById(R.id.layoutSpeedLimitSign)

        tvGreeting = findViewById(R.id.tvGreeting)
        tvVehicleInfo = findViewById(R.id.tvVehicleInfo)
        tvSetupTitle = findViewById(R.id.tvSetupTitle)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvSpeedUnit = findViewById(R.id.tvSpeedUnit)
        tvSpeedLimit = findViewById(R.id.tvSpeedLimit)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)
        tvBattery = findViewById(R.id.tvBattery)
        tvWeather = findViewById(R.id.tvWeather)
        tvRoadName = findViewById(R.id.tvRoadName)
        tvTripKm = findViewById(R.id.tvTripKm)
        tvMaxSpeed = findViewById(R.id.tvMaxSpeed)
        tvAltitude = findViewById(R.id.tvAltitude)
        tvRouteInfo = findViewById(R.id.tvRouteInfo)

        ivAlbumArt = findViewById(R.id.ivAlbumArt)
        tvSongTitle = findViewById(R.id.tvSongTitle)
        tvSongArtist = findViewById(R.id.tvSongArtist)

        etName = findViewById(R.id.etName)
        etVehicle = findViewById(R.id.etVehicle)
        etPlate = findViewById(R.id.etPlate)
        etDestination = findViewById(R.id.etDestination)
        lvSuggestions = findViewById(R.id.lvSuggestions)
        gvApps = findViewById(R.id.gvApps)
        btnSearchRoute = findViewById(R.id.btnSearchRoute)
        btnClearRoute = findViewById(R.id.btnClearRoute)
        btnStartNavigation = findViewById(R.id.btnStartNavigation)
        btnSaveProfile = findViewById(R.id.btnSaveProfile)
        btnUnitToggle = findViewById(R.id.btnUnitToggle)
        btnLimitToggle = findViewById(R.id.btnLimitToggle)

        mapView = findViewById(R.id.mapView)
        mapView.onCreate(savedInstanceState)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // Dibujar borde redondo rojo estilo señal de tránsito para el límite de velocidad
        val signBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(10, Color.parseColor("#FF2E2E"))
        }
        layoutSpeedLimitSign.background = signBg

        // Cargar preferencias
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        accentColorHex = prefs.getString("accent_color", "#FF2E2E") ?: "#FF2E2E"
        mapStyleUrl = prefs.getString("map_style", "https://tiles.openfreemap.org/styles/liberty")
            ?: "https://tiles.openfreemap.org/styles/liberty"
        useMph = prefs.getBoolean("use_mph", false)
        defaultSpeedLimitKmh = prefs.getInt("default_limit", 90)
        activeRoadLimitKmh = defaultSpeedLimitKmh
        updateUnitAndLimitLabels()
        applyThemeColors()

        // Tocar Trip / Máx para reiniciar
        layoutTripStats.setOnClickListener {
            tripDistanceMeters = 0.0
            maxSpeedKmh = 0
            tvTripKm.text = "0.0"
            tvMaxSpeed.text = "0"
            Toast.makeText(this, "Viaje reiniciado", Toast.LENGTH_SHORT).show()
        }

        // Botones de Volumen a los lados de la carátula
        findViewById<Button>(R.id.btnVolDown).setOnClickListener {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        }
        findViewById<Button>(R.id.btnVolUp).setOnClickListener {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        }

        // Botones de Ajustes
        findViewById<Button>(R.id.btnCloseSettings).setOnClickListener { showDashboard() }
        findViewById<Button>(R.id.btnColorRed).setOnClickListener { setAccentColor("#FF2E2E") }
        findViewById<Button>(R.id.btnColorBlue).setOnClickListener { setAccentColor("#2979FF") }
        findViewById<Button>(R.id.btnColorGreen).setOnClickListener { setAccentColor("#1DB954") }
        findViewById<Button>(R.id.btnColorAmber).setOnClickListener { setAccentColor("#FFB300") }

        findViewById<Button>(R.id.btnMapLight).setOnClickListener {
            setMapStyleUrl("https://tiles.openfreemap.org/styles/liberty", "Mapa Claro activado")
        }
        findViewById<Button>(R.id.btnMapDark).setOnClickListener {
            setMapStyleUrl("https://tiles.openfreemap.org/styles/positron", "Mapa Minimalista activado")
        }

        btnUnitToggle.setOnClickListener {
            useMph = !useMph
            prefs.edit().putBoolean("use_mph", useMph).apply()
            updateUnitAndLimitLabels()
        }

        btnLimitToggle.setOnClickListener {
            val limits = listOf(50, 70, 90, 100, 110)
            val nextIdx = (limits.indexOf(defaultSpeedLimitKmh) + 1) % limits.size
            defaultSpeedLimitKmh = limits[nextIdx]
            activeRoadLimitKmh = defaultSpeedLimitKmh
            prefs.edit().putInt("default_limit", defaultSpeedLimitKmh).apply()
            updateUnitAndLimitLabels()
        }

        findViewById<Button>(R.id.btnSetHomeLauncher).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Ve a Ajustes > Apps > App de inicio y elige MotoDash", Toast.LENGTH_LONG).show()
            }
        }

        // Cajón de Apps
        findViewById<Button>(R.id.btnOpenApps).setOnClickListener { openAppsDrawer() }
        findViewById<Button>(R.id.btnCloseApps).setOnClickListener { layoutAppsDrawer.visibility = View.GONE }

        mapView.getMapAsync { map ->
            mapLibreMap = map
            loadMapStyle(map)
        }

        fetchWeather(-3.2581, -79.9554)

        etDestination.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchRunnable?.let { searchHandler.removeCallbacks(it) }
                val q = s?.toString()?.trim() ?: ""
                if (q.length < 3) {
                    lvSuggestions.visibility = View.GONE
                    return
                }
                searchRunnable = Runnable { fetchSuggestions(q) }
                searchHandler.postDelayed(searchRunnable!!, 450)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        lvSuggestions.setOnItemClickListener { _, _, position, _ ->
            val selected = currentSuggestions[position]
            lvSuggestions.visibility = View.GONE
            etDestination.setText(selected.label.substringBefore(","))
            hideKeyboard()
            drawRouteTo(LatLng(selected.lat, selected.lon), selected.label.substringBefore(","))
        }

        btnSearchRoute.setOnClickListener {
            hideKeyboard()
            lvSuggestions.visibility = View.GONE
            val q = etDestination.text.toString().trim()
            if (q.isNotEmpty()) {
                if (currentSuggestions.isNotEmpty()) {
                    val s = currentSuggestions[0]
                    drawRouteTo(LatLng(s.lat, s.lon), s.label.substringBefore(","))
                } else {
                    fetchSuggestions(q, autoPickFirst = true)
                }
            }
        }

        btnStartNavigation.setOnClickListener {
            isNavigating = !isNavigating
            if (isNavigating) {
                btnStartNavigation.text = "DETENER"
                btnStartNavigation.setBackgroundColor(Color.parseColor("#FF2E2E"))
                val target = lastLocation?.let { LatLng(it.latitude, it.longitude) }
                    ?: LatLng(-3.2581, -79.9554)
                val bearing = lastLocation?.takeIf { it.hasBearing() }?.bearing?.toDouble() ?: 0.0
                val cam = CameraPosition.Builder()
                    .target(target)
                    .zoom(17.5)
                    .tilt(55.0)
                    .bearing(bearing)
                    .build()
                mapLibreMap?.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 900)
            } else {
                btnStartNavigation.text = "INICIAR"
                btnStartNavigation.setBackgroundColor(Color.parseColor("#1DB954"))
                currentRouteBounds?.let { bounds ->
                    mapLibreMap?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80), 800)
                } ?: mapLibreMap?.animateCamera(CameraUpdateFactory.tiltTo(0.0), 600)
            }
        }

        btnClearRoute.setOnClickListener { clearRoute() }

        findViewById<Button>(R.id.btnCenterMap).setOnClickListener {
            lastLocation?.let {
                val cam = CameraPosition.Builder()
                    .target(LatLng(it.latitude, it.longitude))
                    .zoom(if (isNavigating) 17.5 else 15.5)
                    .tilt(if (isNavigating) 55.0 else 0.0)
                    .bearing(if (isNavigating && it.hasBearing()) it.bearing.toDouble() else 0.0)
                    .build()
                mapLibreMap?.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 700)
            } ?: Toast.makeText(this, "Esperando señal GPS...", Toast.LENGTH_SHORT).show()
        }

        btnSaveProfile.setOnClickListener { saveProfile() }
        findViewById<LinearLayout>(R.id.btnEditProfile).setOnClickListener { showSetupScreen() }

        findViewById<Button>(R.id.btnPrevTrack).setOnClickListener {
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            searchHandler.postDelayed({ syncCurrentMediaInfo() }, 600)
        }
        findViewById<Button>(R.id.btnNextTrack).setOnClickListener {
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            searchHandler.postDelayed({ syncCurrentMediaInfo() }, 600)
        }
        findViewById<Button>(R.id.btnPlayPause).setOnClickListener {
            onPlayPauseClicked()
            searchHandler.postDelayed({ syncCurrentMediaInfo() }, 600)
        }

        MediaListenerService.onMediaUpdate = { title, artist, art ->
            runOnUiThread {
                tvSongTitle.text = title
                tvSongArtist.text = artist
                if (art != null) ivAlbumArt.setImageBitmap(art)
            }
        }

        // Entrar SIEMPRE directo al tablero principal
        loadProfileToUI()
        showDashboard()
        checkAndStartGps()
    }

    private fun updateUnitAndLimitLabels() {
        tvSpeedUnit.text = if (useMph) "MPH" else "KM/H"
        btnUnitToggle.text = if (useMph) "UNIDAD: MPH" else "UNIDAD: KM/H"
        val shownLimit = if (useMph) (activeRoadLimitKmh * 0.621371).toInt() else activeRoadLimitKmh
        tvSpeedLimit.text = shownLimit.toString()
        val shownDefault = if (useMph) (defaultSpeedLimitKmh * 0.621371).toInt() else defaultSpeedLimitKmh
        btnLimitToggle.text = "LÍMITE: $shownDefault"
    }

    private fun fetchRoadSpeedLimit(lat: Double, lon: Double) {
        val now = System.currentTimeMillis()
        if (now - lastSpeedLimitFetchMs < 20_000L && lastSpeedLimitFetchMs != 0L) return
        lastSpeedLimitFetchMs = now
        thread {
            try {
                val query = "[out:json];way(around:25,$lat,$lon)[\"maxspeed\"];out tags 1;"
                val url = "https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(query, "UTF-8")
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val elements = json.optJSONArray("elements")
                if (elements != null && elements.length() > 0) {
                    val tags = elements.getJSONObject(0).optJSONObject("tags")
                    val raw = tags?.optString("maxspeed").orEmpty()
                    val digits = Regex("\\d+").find(raw)?.value?.toIntOrNull()
                    if (digits != null && digits in 15..160) {
                        activeRoadLimitKmh = digits
                        runOnUiThread { updateUnitAndLimitLabels() }
                        return@thread
                    }
                }
                activeRoadLimitKmh = defaultSpeedLimitKmh
                runOnUiThread { updateUnitAndLimitLabels() }
            } catch (_: Exception) {}
        }
    }

    private fun loadMapStyle(map: MapLibreMap) {
        map.setStyle(mapStyleUrl) { style ->
            routeSource = GeoJsonSource(routeSourceId, FeatureCollection.fromFeatures(emptyList()))
            style.addSource(routeSource!!)
            val lineLayer = LineLayer(routeLayerId, routeSourceId).withProperties(
                PropertyFactory.lineColor(Color.parseColor(accentColorHex)),
                PropertyFactory.lineWidth(7f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
            style.addLayer(lineLayer)

            if (map.cameraPosition.target == null) {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(-3.2581, -79.9554))
                    .zoom(14.0)
                    .tilt(0.0)
                    .build()
            }
            enableMapLocationComponent(style)
        }
    }

    private fun setAccentColor(hex: String) {
        accentColorHex = hex
        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("accent_color", hex).apply()
        applyThemeColors()
        mapLibreMap?.style?.getLayerAs<LineLayer>(routeLayerId)
            ?.setProperties(PropertyFactory.lineColor(Color.parseColor(hex)))
        Toast.makeText(this, "Color aplicado", Toast.LENGTH_SHORT).show()
    }

    private fun setMapStyleUrl(url: String, msg: String) {
        mapStyleUrl = url
        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("map_style", url).apply()
        mapLibreMap?.let { loadMapStyle(it) }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun applyThemeColors() {
        val c = Color.parseColor(accentColorHex)
        btnSearchRoute.setBackgroundColor(c)
        btnSaveProfile.setBackgroundColor(c)
        tvSpeedUnit.setTextColor(c)
        tvMaxSpeed.setTextColor(c)
        tvWeather.setTextColor(c)
        tvVehicleInfo.setTextColor(c)
        tvSetupTitle.setTextColor(c)
    }

    private fun openAppsDrawer() {
        layoutAppsDrawer.visibility = View.VISIBLE
        if (installedApps.isEmpty()) {
            thread {
                val pm = packageManager
                val intent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val apps = pm.queryIntentActivities(intent, 0)
                    .filter { it.activityInfo.packageName != packageName }
                    .map {
                        AppEntry(
                            it.loadLabel(pm).toString(),
                            it.activityInfo.packageName,
                            it.loadIcon(pm)
                        )
                    }
                    .sortedBy { it.label.lowercase(Locale.getDefault()) }

                runOnUiThread {
                    installedApps = apps
                    gvApps.adapter = AppsAdapter(this, apps)
                }
            }
        }
    }

    private class AppsAdapter(
        private val context: Context,
        private val items: List<AppEntry>
    ) : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val app = items[position]
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(6, 10, 6, 10)
            }
            val icon = ImageView(context).apply {
                setImageDrawable(app.icon)
                layoutParams = LinearLayout.LayoutParams(96, 96)
            }
            val label = TextView(context).apply {
                text = app.label
                setTextColor(Color.WHITE)
                textSize = 11f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, 6, 0, 0)
            }
            container.addView(icon)
            container.addView(label)
            container.setOnClickListener {
                context.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                    context.startActivity(it)
                }
            }
            return container
        }
    }

    override fun onBackPressed() {
        when {
            layoutAppsDrawer.visibility == View.VISIBLE -> layoutAppsDrawer.visibility = View.GONE
            layoutSetup.visibility == View.VISIBLE -> showDashboard()
            else -> { /* no-op en modo inicio */ }
        }
    }

    private fun fetchWeather(lat: Double, lon: Double) {
        val now = System.currentTimeMillis()
        if (now - lastWeatherFetchMs < 600_000L && lastWeatherFetchMs != 0L) return
        lastWeatherFetchMs = now
        thread {
            try {
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current_weather=true"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 7000
                    readTimeout = 7000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val current = json.getJSONObject("current_weather")
                val temp = current.getDouble("temperature").toInt()
                runOnUiThread { tvWeather.text = "${temp}°C" }
            } catch (_: Exception) {}
        }
    }

    private fun fetchRoadName(lat: Double, lon: Double) {
        val now = System.currentTimeMillis()
        if (now - lastRoadFetchMs < 15_000L && lastRoadFetchMs != 0L) return
        lastRoadFetchMs = now
        thread {
            try {
                val url = "https://nominatim.openstreetmap.org/reverse?format=json&lat=$lat&lon=$lon&zoom=17"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 7000
                    readTimeout = 7000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val addr = json.optJSONObject("address")
                val road = addr?.optString("road").orEmpty()
                    .ifEmpty { addr?.optString("suburb").orEmpty() }
                    .ifEmpty { addr?.optString("city").orEmpty() }
                if (road.isNotEmpty()) {
                    runOnUiThread { tvRoadName.text = road }
                }
            } catch (_: Exception) {}
        }
    }

    private fun enableMapLocationComponent(style: Style) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val locationComponent = mapLibreMap?.locationComponent ?: return
            locationComponent.activateLocationComponent(
                LocationComponentActivationOptions.builder(this, style).build()
            )
            locationComponent.isLocationComponentEnabled = true
            locationComponent.renderMode = RenderMode.COMPASS
        } catch (_: SecurityException) {}
    }

    private fun onPlayPauseClicked() {
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        if (!enabled) {
            Toast.makeText(this, "Activa MotoDash para mostrar carátulas de Spotify", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            return
        }

        if (!audioManager.isMusicActive && MediaListenerService.currentTitle == "Sin reproducción") {
            openExternalApp("com.spotify.music", "https://open.spotify.com")
        } else {
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }

    private fun syncCurrentMediaInfo() {
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        if (enabled) {
            MediaListenerService.refreshNow(this)
            tvSongTitle.text = MediaListenerService.currentTitle
            tvSongArtist.text = MediaListenerService.currentArtist
            MediaListenerService.currentArt?.let { ivAlbumArt.setImageBitmap(it) }
        }
    }

    private fun fetchSuggestions(query: String, autoPickFirst: Boolean = false) {
        thread {
            try {
                val encoded = URLEncoder.encode("$query, Ecuador", "UTF-8")
                val url = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=5"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val text = conn.inputStream.bufferedReader().readText()
                val arr = JSONArray(text)
                val results = ArrayList<PlaceSuggestion>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    results.add(
                        PlaceSuggestion(
                            obj.getString("display_name"),
                            obj.getString("lat").toDouble(),
                            obj.getString("lon").toDouble()
                        )
                    )
                }

                runOnUiThread {
                    currentSuggestions = results
                    if (results.isEmpty()) {
                        lvSuggestions.visibility = View.GONE
                        if (autoPickFirst) Toast.makeText(this, "No se encontró: $query", Toast.LENGTH_SHORT).show()
                        return@runOnUiThread
                    }
                    if (autoPickFirst) {
                        val first = results[0]
                        drawRouteTo(LatLng(first.lat, first.lon), first.label.substringBefore(","))
                    } else {
                        val labels = results.map { it.label.split(",").take(2).joinToString(",") }
                        lvSuggestions.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
                        lvSuggestions.visibility = View.VISIBLE
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun drawRouteTo(destPoint: LatLng, label: String) {
        layoutRouteBar.visibility = View.VISIBLE
        tvRouteInfo.text = "Calculando ruta..."
        btnStartNavigation.visibility = View.GONE

        val origin = lastLocation?.let { LatLng(it.latitude, it.longitude) }
            ?: LatLng(-3.2581, -79.9554)

        thread {
            try {
                val routeUrl = "https://router.project-osrm.org/route/v1/driving/" +
                        "${origin.longitude},${origin.latitude};${destPoint.longitude},${destPoint.latitude}" +
                        "?overview=full&geometries=geojson"
                val conn = (URL(routeUrl).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val firstRoute = json.getJSONArray("routes").getJSONObject(0)
                val distanceKm = firstRoute.getDouble("distance") / 1000.0
                val durationMin = (firstRoute.getDouble("duration") / 60.0).toInt()
                val hours = durationMin / 60
                val mins = durationMin % 60
                val timeStr = if (hours > 0) "${hours}h ${mins}m" else "${mins} min"

                val coords = firstRoute.getJSONObject("geometry").getJSONArray("coordinates")
                val points = ArrayList<Point>()
                val boundsBuilder = LatLngBounds.Builder()
                for (i in 0 until coords.length()) {
                    val c = coords.getJSONArray(i)
                    val lon = c.getDouble(0)
                    val lat = c.getDouble(1)
                    points.add(Point.fromLngLat(lon, lat))
                    boundsBuilder.include(LatLng(lat, lon))
                }
                val bounds = boundsBuilder.build()

                runOnUiThread {
                    isNavigating = false
                    currentRouteBounds = bounds
                    routeSource?.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(points)))
                    mapLibreMap?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80), 800)

                    layoutRouteBar.visibility = View.VISIBLE
                    tvRouteInfo.text = String.format(Locale.US, "%s • %.1f km • %s", label, distanceKm, timeStr)
                    btnStartNavigation.visibility = View.VISIBLE
                    btnStartNavigation.text = "INICIAR"
                    btnStartNavigation.setBackgroundColor(Color.parseColor("#1DB954"))
                    btnClearRoute.visibility = View.VISIBLE
                }
            } catch (_: Exception) {
                runOnUiThread {
                    tvRouteInfo.text = "Error al calcular ruta"
                    btnStartNavigation.visibility = View.GONE
                }
            }
        }
    }

    private fun clearRoute() {
        isNavigating = false
        currentRouteBounds = null
        routeSource?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        layoutRouteBar.visibility = View.GONE
        btnClearRoute.visibility = View.GONE
        mapLibreMap?.animateCamera(CameraUpdateFactory.tiltTo(0.0), 500)
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableFullScreen()
    }

    private fun sendMediaKey(keyCode: Int) {
        val eventTime = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
        enableFullScreen()
    }

    private fun saveProfile() {
        val name = etName.text.toString().trim().ifEmpty { "Piloto" }
        val vehicle = etVehicle.text.toString().trim()
        val plate = etPlate.text.toString().trim().uppercase(Locale.getDefault())

        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("driver_name", name)
            .putString("vehicle_name", vehicle)
            .putString("vehicle_plate", plate)
            .apply()

        loadProfileToUI()
        showDashboard()
    }

    private fun loadProfileToUI() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        tvGreeting.text = prefs.getString("driver_name", "Piloto")
        val vehicle = prefs.getString("vehicle_name", "").orEmpty()
        val plate = prefs.getString("vehicle_plate", "").orEmpty()
        val info = listOf(vehicle, plate).filter { it.isNotEmpty() }.joinToString(" • ")
        if (info.isNotEmpty()) {
            tvVehicleInfo.text = info
            tvVehicleInfo.visibility = View.VISIBLE
        } else {
            tvVehicleInfo.visibility = View.GONE
        }
    }

    private fun showSetupScreen() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        etName.setText(prefs.getString("driver_name", ""))
        etVehicle.setText(prefs.getString("vehicle_name", ""))
        etPlate.setText(prefs.getString("vehicle_plate", ""))
        layoutAppsDrawer.visibility = View.GONE
        layoutSetup.visibility = View.VISIBLE
    }

    private fun showDashboard() {
        layoutSetup.visibility = View.GONE
        layoutDashboard.visibility = View.VISIBLE
    }

    private fun checkAndStartGps() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                reqLocationCode
            )
            return
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
            tvGpsStatus.text = "GPS ON"
            mapLibreMap?.style?.let { enableMapLocationComponent(it) }
        } catch (_: SecurityException) {
            tvGpsStatus.text = "GPS OFF"
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqLocationCode && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            checkAndStartGps()
        } else {
            tvGpsStatus.text = "Sin GPS"
        }
    }

    override fun onLocationChanged(location: Location) {
        val speedKmh = (location.speed * 3.6f).toInt()
        val displaySpeed = if (useMph) (speedKmh * 0.621371f).toInt() else speedKmh
        tvSpeed.text = displaySpeed.toString()
        tvGpsStatus.text = "GPS ±${location.accuracy.toInt()}m"

        // Alerta visual de exceso de velocidad comparando contra el límite real de la carretera
        tvSpeed.setTextColor(
            if (speedKmh > activeRoadLimitKmh) Color.parseColor("#FF2E2E") else Color.WHITE
        )

        if (speedKmh > maxSpeedKmh) {
            maxSpeedKmh = speedKmh
            val shownMax = if (useMph) (maxSpeedKmh * 0.621371f).toInt() else maxSpeedKmh
            tvMaxSpeed.text = shownMax.toString()
        }

        if (location.hasAltitude()) {
            tvAltitude.text = "${location.altitude.toInt()}m"
        }

        lastLocation?.let { prev ->
            val delta = prev.distanceTo(location)
            if (delta in 2f..200f && speedKmh >= 2) {
                tripDistanceMeters += delta
                tvTripKm.text = String.format(Locale.US, "%.1f", tripDistanceMeters / 1000.0)
            }
        }

        lastLocation = location
        fetchWeather(location.latitude, location.longitude)
        fetchRoadName(location.latitude, location.longitude)
        fetchRoadSpeedLimit(location.latitude, location.longitude)

        if (isNavigating) {
            val cam = CameraPosition.Builder()
                .target(LatLng(location.latitude, location.longitude))
                .zoom(17.5)
                .tilt(55.0)
                .bearing(if (location.hasBearing()) location.bearing.toDouble() else 0.0)
                .build()
            mapLibreMap?.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 500)
        } else if (currentRouteBounds == null) {
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newLatLng(LatLng(location.latitude, location.longitude)),
                500
            )
        }
    }

    private fun openExternalApp(packageName: String, fallbackUrl: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) startActivity(intent)
        else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        enableFullScreen()
        syncCurrentMediaInfo()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        mapView.onPause()
    }

    override fun onStop() {
        super.onStop()
        mapView.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    override fun onDestroy() {
        super.onDestroy()
        locationManager.removeUpdates(this)
        mapView.onDestroy()
    }
}
