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
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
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

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var layoutDashboard: LinearLayout
    private lateinit var layoutSetup: LinearLayout

    private lateinit var tvGreeting: TextView
    private lateinit var tvVehicleInfo: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvOdometer: TextView
    private lateinit var progressOil: ProgressBar
    private lateinit var tvGpsStatus: TextView
    private lateinit var tvRouteInfo: TextView

    private lateinit var etName: EditText
    private lateinit var etVehicle: EditText
    private lateinit var etPlate: EditText
    private lateinit var etDestination: EditText
    private lateinit var btnClearRoute: Button

    private lateinit var mapView: MapView
    private var locationOverlay: MyLocationNewOverlay? = null
    private var routeLine: Polyline? = null
    private var destinationMarker: Marker? = null
    private lateinit var locationManager: LocationManager
    private lateinit var audioManager: AudioManager

    private var lastLocation: Location? = null
    private var odometerKm: Float = 0f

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
        tvOdometer = findViewById(R.id.tvOdometer)
        progressOil = findViewById(R.id.progressOil)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)
        tvRouteInfo = findViewById(R.id.tvRouteInfo)

        etName = findViewById(R.id.etName)
        etVehicle = findViewById(R.id.etVehicle)
        etPlate = findViewById(R.id.etPlate)
        etDestination = findViewById(R.id.etDestination)
        btnClearRoute = findViewById(R.id.btnClearRoute)

        mapView = findViewById(R.id.mapView)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // Mapa
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)
        mapView.controller.setZoom(15.0)
        mapView.controller.setCenter(GeoPoint(-3.2581, -79.9554)) // Machala por defecto

        // Odómetro guardado
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        odometerKm = prefs.getFloat("odometer_km", 0f)
        updateOdometerUI()

        // Perfil y botones
        findViewById<Button>(R.id.btnSaveProfile).setOnClickListener { saveProfile() }
        findViewById<LinearLayout>(R.id.btnEditProfile).setOnClickListener { showSetupScreen() }

        findViewById<Button>(R.id.btnSearchRoute).setOnClickListener {
            hideKeyboard()
            val query = etDestination.text.toString().trim()
            if (query.isNotEmpty()) {
                searchAndDrawRoute(query)
            } else {
                Toast.makeText(this, "Escribe un destino (ej. Guayaquil)", Toast.LENGTH_SHORT).show()
            }
        }

        btnClearRoute.setOnClickListener { clearRoute() }

        findViewById<Button>(R.id.btnCenterMap).setOnClickListener {
            lastLocation?.let {
                mapView.controller.animateTo(GeoPoint(it.latitude, it.longitude))
                mapView.controller.setZoom(16.0)
            } ?: Toast.makeText(this, "Esperando señal GPS...", Toast.LENGTH_SHORT).show()
        }

        // Controles multimedia reales (funcionan con Spotify en segundo plano)
        findViewById<Button>(R.id.btnPrevTrack).setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        findViewById<Button>(R.id.btnPlayPause).setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        findViewById<Button>(R.id.btnNextTrack).setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
        findViewById<Button>(R.id.btnOpenSpotify).setOnClickListener {
            openExternalApp("com.spotify.music", "https://open.spotify.com")
        }

        findViewById<Button>(R.id.btnResetOdometer).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reiniciar odómetro de aceite")
                .setMessage("¿Seguro que deseas poner el contador en 0.0 km?")
                .setPositiveButton("Reiniciar") { _, _ ->
                    odometerKm = 0f
                    prefs.edit().putFloat("odometer_km", 0f).apply()
                    updateOdometerUI()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        if (prefs.contains("driver_name")) {
            loadProfileToUI()
            showDashboard()
            checkAndStartGps()
        } else {
            showSetupScreen()
        }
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

    private fun searchAndDrawRoute(query: String) {
        tvRouteInfo.visibility = View.VISIBLE
        tvRouteInfo.text = "Buscando ruta a $query..."

        val origin = lastLocation?.let { GeoPoint(it.latitude, it.longitude) }
            ?: GeoPoint(-3.2581, -79.9554) // Si aún no hay GPS, parte de Machala

        thread {
            try {
                // 1. Buscar coordenadas del destino (Nominatim OpenStreetMap)
                val encoded = URLEncoder.encode("$query, Ecuador", "UTF-8")
                val geoUrl = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=1"
                val geoConn = (URL(geoUrl).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val geoText = geoConn.inputStream.bufferedReader().readText()
                val geoArr = JSONArray(geoText)
                if (geoArr.length() == 0) {
                    runOnUiThread {
                        tvRouteInfo.text = "No se encontró: $query"
                    }
                    return@thread
                }

                val destObj = geoArr.getJSONObject(0)
                val destLat = destObj.getString("lat").toDouble()
                val destLon = destObj.getString("lon").toDouble()
                val destPoint = GeoPoint(destLat, destLon)

                // 2. Calcular ruta en carretera (OSRM gratuito)
                val routeUrl = "https://router.project-osrm.org/route/v1/driving/" +
                        "${origin.longitude},${origin.latitude};${destPoint.longitude},${destPoint.latitude}" +
                        "?overview=full&geometries=geojson"
                val routeConn = (URL(routeUrl).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "MotoDashNVTech/1.0")
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                val routeText = routeConn.inputStream.bufferedReader().readText()
                val routeJson = JSONObject(routeText)
                val firstRoute = routeJson.getJSONArray("routes").getJSONObject(0)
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
                        title = query
                    }
                    mapView.overlays.add(destinationMarker)

                    val box = BoundingBox.fromGeoPointsSafe(points)
                    mapView.zoomToBoundingBox(box, true, 80)

                    tvRouteInfo.visibility = View.VISIBLE
                    tvRouteInfo.text = String.format(Locale.US, "Ruta: %.1f km • %s", distanceKm, timeStr)
                    btnClearRoute.visibility = View.VISIBLE
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvRouteInfo.text = "Error de conexión al calcular ruta"
                }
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
        val name = prefs.getString("driver_name", "Piloto") ?: "Piloto"
        val vehicle = prefs.getString("vehicle_name", "Moto") ?: "Moto"
        val plate = prefs.getString("vehicle_plate", "---") ?: "---"

        tvGreeting.text = name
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
        } catch (e: SecurityException) {
            tvGpsStatus.text = "GPS OFF"
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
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

        lastLocation?.let { prev ->
            val distanceMeters = prev.distanceTo(location)
            if (distanceMeters in 2f..200f) {
                odometerKm += distanceMeters / 1000f
                getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                    .edit()
                    .putFloat("odometer_km", odometerKm)
                    .apply()
                updateOdometerUI()
            }
        }
        lastLocation = location
        if (routeLine == null) {
            mapView.controller.animateTo(GeoPoint(location.latitude, location.longitude))
        }
    }

    private fun updateOdometerUI() {
        tvOdometer.text = String.format(Locale.US, "%.1f / 2000 km", odometerKm)
        progressOil.progress = odometerKm.toInt().coerceAtMost(2000)
    }

    private fun openExternalApp(packageName: String, fallbackUrl: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            startActivity(intent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
        }
    }

    override fun onResume() {
        super.onResume()
        enableFullScreen()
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
