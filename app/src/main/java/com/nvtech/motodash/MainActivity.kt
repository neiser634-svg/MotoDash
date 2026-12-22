package com.nvtech.motodash

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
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
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread

data class PlaceSuggestion(val label: String, val lat: Double, val lon: Double)

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var layoutDashboard: LinearLayout
    private lateinit var layoutSetup: LinearLayout

    private lateinit var tvGreeting: TextView
    private lateinit var tvVehicleInfo: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvGpsStatus: TextView
    private lateinit var tvRouteInfo: TextView

    private lateinit var ivAlbumArt: ImageView
    private lateinit var tvSongTitle: TextView
    private lateinit var tvSongArtist: TextView
    private lateinit var btnEnableNotif: Button

    private lateinit var etName: EditText
    private lateinit var etVehicle: EditText
    private lateinit var etPlate: EditText
    private lateinit var etDestination: EditText
    private lateinit var lvSuggestions: ListView
    private lateinit var btnClearRoute: Button

    private lateinit var mapView: MapView
    private var locationOverlay: MyLocationNewOverlay? = null
    private var routeLine: Polyline? = null
    private var destinationMarker: Marker? = null
    private lateinit var locationManager: LocationManager
    private lateinit var audioManager: AudioManager

    private var lastLocation: Location? = null
    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRunnable: Runnable? = null
    private var currentSuggestions: List<PlaceSuggestion> = emptyList()

    private val prefsName = "MotoDashPrefs"
    private val reqLocationCode = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().load(
            applicationContext,
            getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        )
        Configuration.getInstance().userAgentValue = "MotoDashNVTech/1.0"

        setContentView(R.layout.activity_main)
        enableFullScreen()

        layoutDashboard = findViewById(R.id.layoutDashboard)
        layoutSetup = findViewById(R.id.layoutSetup)

        tvGreeting = findViewById(R.id.tvGreeting)
        tvVehicleInfo = findViewById(R.id.tvVehicleInfo)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)
        tvRouteInfo = findViewById(R.id.tvRouteInfo)

        ivAlbumArt = findViewById(R.id.ivAlbumArt)
        tvSongTitle = findViewById(R.id.tvSongTitle)
        tvSongArtist = findViewById(R.id.tvSongArtist)
        btnEnableNotif = findViewById(R.id.btnEnableNotif)

        etName = findViewById(R.id.etName)
        etVehicle = findViewById(R.id.etVehicle)
        etPlate = findViewById(R.id.etPlate)
        etDestination = findViewById(R.id.etDestination)
        lvSuggestions = findViewById(R.id.lvSuggestions)
        btnClearRoute = findViewById(R.id.btnClearRoute)

        mapView = findViewById(R.id.mapView)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // Mapa
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)
        mapView.controller.setZoom(15.0)
        mapView.controller.setCenter(GeoPoint(-3.2581, -79.9554))

        // Autocompletado de destinos mientras escribes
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
            drawRouteTo(GeoPoint(selected.lat, selected.lon), selected.label.substringBefore(","))
        }

        findViewById<Button>(R.id.btnSearchRoute).setOnClickListener {
            hideKeyboard()
            lvSuggestions.visibility = View.GONE
            val q = etDestination.text.toString().trim()
            if (q.isNotEmpty()) {
                if (currentSuggestions.isNotEmpty()) {
                    val s = currentSuggestions[0]
                    drawRouteTo(GeoPoint(s.lat, s.lon), s.label.substringBefore(","))
                } else {
                    fetchSuggestions(q, autoPickFirst = true)
                }
            }
        }

        btnClearRoute.setOnClickListener { clearRoute() }

        findViewById<Button>(R.id.btnCenterMap).setOnClickListener {
            lastLocation?.let {
                mapView.controller.animateTo(GeoPoint(it.latitude, it.longitude))
                mapView.controller.setZoom(16.0)
            } ?: Toast.makeText(this, "Esperando señal GPS...", Toast.LENGTH_SHORT).show()
        }

        // Perfil
        findViewById<Button>(R.id.btnSaveProfile).setOnClickListener { saveProfile() }
        findViewById<LinearLayout>(R.id.btnEditProfile).setOnClickListener { showSetupScreen() }

        // Controles multimedia
        findViewById<Button>(R.id.btnPrevTrack).setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        findViewById<Button>(R.id.btnPlayPause).setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        findViewById<Button>(R.id.btnNextTrack).setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
        findViewById<Button>(R.id.btnOpenSpotify).setOnClickListener {
            openExternalApp("com.spotify.music", "https://open.spotify.com")
        }
        btnEnableNotif.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        // Listener en vivo para la carátula y canción de Spotify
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

    private fun checkNotificationPermission() {
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        btnEnableNotif.visibility = if (enabled) View.GONE else View.VISIBLE
        if (enabled) {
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
                        drawRouteTo(GeoPoint(first.lat, first.lon), first.label.substringBefore(","))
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

    private fun drawRouteTo(destPoint: GeoPoint, label: String) {
        tvRouteInfo.visibility = View.VISIBLE
        tvRouteInfo.text = "Calculando ruta a $label..."

        val origin = lastLocation?.let { GeoPoint(it.latitude, it.longitude) }
            ?: GeoPoint(-3.2581, -79.9554)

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
                val points = ArrayList<GeoPoint>()
                for (i in 0 until coords.length()) {
                    val c = coords.getJSONArray(i)
                    points.add(GeoPoint(c.getDouble(1), c.getDouble(0)))
                }

                runOnUiThread {
                    clearRoute()
                    routeLine = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.parseColor("#FF2E2E")
                        outlinePaint.strokeWidth = 10f
                    }
                    mapView.overlays.add(routeLine)

                    destinationMarker = Marker(mapView).apply {
                        position = destPoint
                        title = label
                    }
                    mapView.overlays.add(destinationMarker)

                    mapView.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(points), true, 80)
                    tvRouteInfo.visibility = View.VISIBLE
                    tvRouteInfo.text = String.format(Locale.US, "%s • %.1f km • %s", label, distanceKm, timeStr)
                    btnClearRoute.visibility = View.VISIBLE
                }
            } catch (_: Exception) {
                runOnUiThread { tvRouteInfo.text = "Error al calcular ruta" }
            }
        }
    }

    private fun clearRoute() {
        routeLine?.let { mapView.overlays.remove(it) }
        destinationMarker?.let { mapView.overlays.remove(it) }
        routeLine = null
        destinationMarker = null
        tvRouteInfo.visibility = View.GONE
        btnClearRoute.visibility = View.GONE
        mapView.invalidate()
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

        if (name.isEmpty() || vehicle.isEmpty() || plate.isEmpty()) {
            Toast.makeText(this, "Completa tu nombre, vehículo y placa", Toast.LENGTH_SHORT).show()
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
        val vehicle = prefs.getString("vehicle_name", "Moto")
        val plate = prefs.getString("vehicle_plate", "---")
        tvVehicleInfo.text = "$vehicle • $plate"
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
            if (locationOverlay == null) {
                locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
                locationOverlay?.enableMyLocation()
                mapView.overlays.add(locationOverlay)
            }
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
        tvSpeed.text = (location.speed * 3.6f).toInt().toString()
        tvGpsStatus.text = "GPS ±${location.accuracy.toInt()}m"
        lastLocation = location
        if (routeLine == null) {
            mapView.controller.animateTo(GeoPoint(location.latitude, location.longitude))
        }
    }

    private fun openExternalApp(packageName: String, fallbackUrl: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) startActivity(intent)
        else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
    }

    override fun onResume() {
        super.onResume()
        enableFullScreen()
        checkNotificationPermission()
        mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        locationManager.removeUpdates(this)
    }
}
