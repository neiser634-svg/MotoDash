package com.nvtech.motodash

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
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
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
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
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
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

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var layoutDashboard: LinearLayout
    private lateinit var layoutSetup: LinearLayout
    private lateinit var layoutRouteBar: LinearLayout
    private lateinit var layoutTripStats: LinearLayout

    private lateinit var tvGreeting: TextView
    private lateinit var tvVehicleInfo: TextView
    private lateinit var tvSpeed: TextView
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
    private lateinit var btnClearRoute: Button
    private lateinit var btnStartNavigation: Button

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
        layoutRouteBar = findViewById(R.id.layoutRouteBar)
        layoutTripStats = findViewById(R.id.layoutTripStats)

        tvGreeting = findViewById(R.id.tvGreeting)
        tvVehicleInfo = findViewById(R.id.tvVehicleInfo)
        tvSpeed = findViewById(R.id.tvSpeed)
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
        btnClearRoute = findViewById(R.id.btnClearRoute)
        btnStartNavigation = findViewById(R.id.btnStartNavigation)

        mapView = findViewById(R.id.mapView)
        mapView.onCreate(savedInstanceState)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // Tocar la barra de Trip / Máx para reiniciar el viaje
        layoutTripStats.setOnClickListener {
            tripDistanceMeters = 0.0
            maxSpeedKmh = 0
            tvTripKm.text = "0.0"
            tvMaxSpeed.text = "0"
            Toast.makeText(this, "Viaje reiniciado", Toast.LENGTH_SHORT).show()
        }

        mapView.getMapAsync { map ->
            mapLibreMap = map
            map.setStyle("https://tiles.openfreemap.org/styles/liberty") { style ->
                routeSource = GeoJsonSource(routeSourceId, FeatureCollection.fromFeatures(emptyList()))
                style.addSource(routeSource!!)
                val lineLayer = LineLayer(routeLayerId, routeSourceId).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#FF2E2E")),
                    PropertyFactory.lineWidth(7f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
                style.addLayer(lineLayer)

                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(-3.2581, -79.9554))
                    .zoom(14.0)
                    .tilt(0.0)
                    .build()

                enableMapLocationComponent(style)
            }
        }

        // Clima inicial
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

        findViewById<Button>(R.id.btnSearchRoute).setOnClickListener {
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
                Toast.makeText(this, "Vista 3D iniciada", Toast.LENGTH_SHORT).show()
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

        findViewById<Button>(R.id.btnSaveProfile).setOnClickListener { saveProfile() }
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

        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        if (prefs.contains("driver_name")) {
            loadProfileToUI()
            showDashboard()
            checkAndStartGps()
        } else {
            showSetupScreen()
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
                    val displayName = obj.getString("display_name")
                    val lat = obj.getString("lat").toDouble()
                    val lon = obj.getString("lon").toDouble()
                    results.add(PlaceSuggestion(displayName, lat, lon))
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
                        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
                        lvSuggestions.adapter = adapter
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
        val name = etName.text.toString().trim()
        val vehicle = etVehicle.text.toString().trim()
        val plate = etPlate.text.toString().trim().uppercase(Locale.getDefault())

        if (name.isEmpty()) {
            Toast.makeText(this, "Ingresa al menos tu nombre", Toast.LENGTH_SHORT).show()
            return
        }

        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("driver_name", name)
            .putString("vehicle_name", vehicle)
            .putString("vehicle_plate", plate)
            .apply()

        loadProfileToUI()
        showDashboard()
        checkAndStartGps()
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
        layoutDashboard.visibility = View.GONE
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
        tvSpeed.text = speedKmh.toString()
        tvGpsStatus.text = "GPS ±${location.accuracy.toInt()}m"

        if (speedKmh > maxSpeedKmh) {
            maxSpeedKmh = speedKmh
            tvMaxSpeed.text = maxSpeedKmh.toString()
        }

        if (location.hasAltitude()) {
            tvAltitude.text = "${location.altitude.toInt()}m"
        }

        lastLocation?.let { prev ->
            val delta = prev.distanceTo(location)
            // Evitar saltos falsos de GPS
            if (delta in 2f..200f && speedKmh >= 2) {
                tripDistanceMeters += delta
                tvTripKm.text = String.format(Locale.US, "%.1f", tripDistanceMeters / 1000.0)
            }
        }

        lastLocation = location
        fetchWeather(location.latitude, location.longitude)
        fetchRoadName(location.latitude, location.longitude)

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
