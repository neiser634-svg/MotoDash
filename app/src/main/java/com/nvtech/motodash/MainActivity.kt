package com.nvtech.motodash

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.view.View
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
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.util.Locale

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var layoutDashboard: LinearLayout
    private lateinit var layoutSetup: LinearLayout

    private lateinit var tvGreeting: TextView
    private lateinit var tvVehicleInfo: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvOdometer: TextView
    private lateinit var progressOil: ProgressBar
    private lateinit var tvGpsStatus: TextView

    private lateinit var etName: EditText
    private lateinit var etVehicle: EditText
    private lateinit var etPlate: EditText

    private lateinit var mapView: MapView
    private var locationOverlay: MyLocationNewOverlay? = null
    private lateinit var locationManager: LocationManager

    private var lastLocation: Location? = null
    private var odometerKm: Float = 0f

    private val prefsName = "MotoDashPrefs"
    private val reqLocationCode = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configuración obligatoria de OpenStreetMap
        Configuration.getInstance().load(
            applicationContext,
            getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        )
        Configuration.getInstance().userAgentValue = packageName

        setContentView(R.layout.activity_main)

        // Referencias de vistas
        layoutDashboard = findViewById(R.id.layoutDashboard)
        layoutSetup = findViewById(R.id.layoutSetup)

        tvGreeting = findViewById(R.id.tvGreeting)
        tvVehicleInfo = findViewById(R.id.tvVehicleInfo)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvOdometer = findViewById(R.id.tvOdometer)
        progressOil = findViewById(R.id.progressOil)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)

        etName = findViewById(R.id.etName)
        etVehicle = findViewById(R.id.etVehicle)
        etPlate = findViewById(R.id.etPlate)

        mapView = findViewById(R.id.mapView)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        // Configurar mapa
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)
        mapView.controller.setZoom(16.0)
        // Punto inicial por defecto (Machala)
        mapView.controller.setCenter(GeoPoint(-3.2581, -79.9554))

        // Cargar odómetro guardado
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        odometerKm = prefs.getFloat("odometer_km", 0f)
        updateOdometerUI()

        // Botones
        findViewById<Button>(R.id.btnSaveProfile).setOnClickListener { saveProfile() }
        findViewById<Button>(R.id.btnEditProfile).setOnClickListener { showSetupScreen() }

        findViewById<Button>(R.id.btnCenterMap).setOnClickListener {
            lastLocation?.let {
                mapView.controller.animateTo(GeoPoint(it.latitude, it.longitude))
            } ?: Toast.makeText(this, "Esperando señal GPS...", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnOpenMaps).setOnClickListener { openExternalApp("com.google.android.apps.maps", "https://maps.google.com") }
        findViewById<Button>(R.id.btnOpenSpotify).setOnClickListener { openExternalApp("com.spotify.music", "https://open.spotify.com") }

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

        // Mostrar pantalla de inicio o tablero según si ya hay perfil guardado
        if (prefs.contains("driver_name")) {
            loadProfileToUI()
            showDashboard()
            checkAndStartGps()
        } else {
            showSetupScreen()
        }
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

        tvGreeting.text = "Hola, $name"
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
            tvGpsStatus.text = "GPS: Activo"
            if (locationOverlay == null) {
                locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
                locationOverlay?.enableMyLocation()
                locationOverlay?.enableFollowLocation()
                mapView.overlays.add(locationOverlay)
            }
        } catch (e: SecurityException) {
            tvGpsStatus.text = "GPS: Sin permiso"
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
            tvGpsStatus.text = "GPS: Denegado"
        }
    }

    override fun onLocationChanged(location: Location) {
        val speedKmh = (location.speed * 3.6f).toInt()
        tvSpeed.text = speedKmh.toString()
        tvGpsStatus.text = "GPS: OK (±${location.accuracy.toInt()}m)"

        lastLocation?.let { prev ->
            val distanceMeters = prev.distanceTo(location)
            // Filtra saltos pequeños de ruido GPS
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
        mapView.controller.animateTo(GeoPoint(location.latitude, location.longitude))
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
