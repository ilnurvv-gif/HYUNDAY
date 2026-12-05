package com.simplehome.launcher

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.ActivityCompat
import kotlin.math.roundToInt

class MainActivity : Activity(), LocationListener {

    private data class WidgetSlot(
        val index: Int,
        val container: FrameLayout,
        val host: FrameLayout,
        val controls: View,
        val btnAdd: Button,
        val btnRemove: Button
    )

    private data class AppEntry(
        val label: String,
        val packageName: String,
        val icon: Drawable
    )

    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost
    private lateinit var locationManager: LocationManager

    private lateinit var tvSpeed: TextView
    private lateinit var tvGpsStatus: TextView
    private lateinit var btnEditMode: Button
    private lateinit var appsOverlay: View
    private lateinit var appsGrid: GridView
    private lateinit var slots: List<WidgetSlot>

    private var isEditMode = false
    private var pendingSlotIndex = -1

    companion object {
        private const val PREFS_NAME = "simplehome_prefs"
        private const val KEY_WIDGET_PREFIX = "widget_id_slot_"
        private const val APPWIDGET_HOST_ID = 1024
        private const val REQUEST_PICK_APPWIDGET = 101
        private const val REQUEST_CREATE_APPWIDGET = 102
        private const val REQUEST_LOCATION_PERMISSION = 200
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvSpeed = findViewById(R.id.tvSpeed)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)
        btnEditMode = findViewById(R.id.btnEditMode)
        appsOverlay = findViewById(R.id.appsOverlay)
        appsGrid = findViewById(R.id.appsGrid)

        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, APPWIDGET_HOST_ID)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        slots = listOf(
            WidgetSlot(
                index = 0,
                container = findViewById(R.id.slotContainer1),
                host = findViewById(R.id.widgetHost1),
                controls = findViewById(R.id.slotControls1),
                btnAdd = findViewById(R.id.btnAddWidget1),
                btnRemove = findViewById(R.id.btnRemoveWidget1)
            ),
            WidgetSlot(
                index = 1,
                container = findViewById(R.id.slotContainer2),
                host = findViewById(R.id.widgetHost2),
                controls = findViewById(R.id.slotControls2),
                btnAdd = findViewById(R.id.btnAddWidget2),
                btnRemove = findViewById(R.id.btnRemoveWidget2)
            )
        )

        slots.forEach { slot ->
            slot.btnAdd.setOnClickListener { pickWidgetForSlot(slot.index) }
            slot.btnRemove.setOnClickListener { removeWidgetFromSlot(slot.index) }
        }

        val longClickListener = View.OnLongClickListener {
            toggleEditMode()
            true
        }
        findViewById<View>(R.id.rootLayout).setOnLongClickListener(longClickListener)
        findViewById<View>(R.id.leftPanel).setOnLongClickListener(longClickListener)

        btnEditMode.setOnClickListener { toggleEditMode() }

        findViewById<Button>(R.id.btnApps).setOnClickListener { openAppsDrawer() }
        findViewById<Button>(R.id.btnCloseApps).setOnClickListener {
            appsOverlay.visibility = View.GONE
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }

        restoreSavedWidgets()
    }

    private fun toggleEditMode() {
        isEditMode = !isEditMode
        btnEditMode.visibility = if (isEditMode) View.VISIBLE else View.GONE
        slots.forEach { slot ->
            slot.controls.visibility = if (isEditMode) View.VISIBLE else View.GONE
            slot.container.setBackgroundResource(
                if (isEditMode) R.drawable.card_edit_bg else R.drawable.card_bg
            )
        }
    }

    private fun pickWidgetForSlot(slotIndex: Int) {
        pendingSlotIndex = slotIndex
        val appWidgetId = appWidgetHost.allocateAppWidgetId()
        val pickIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        startActivityForResult(pickIntent, REQUEST_PICK_APPWIDGET)
    }

    private fun removeWidgetFromSlot(slotIndex: Int) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oldId = prefs.getInt(KEY_WIDGET_PREFIX + slotIndex, -1)
        if (oldId != -1) {
            appWidgetHost.deleteAppWidgetId(oldId)
            prefs.edit().remove(KEY_WIDGET_PREFIX + slotIndex).apply()
        }
        slots[slotIndex].host.removeAllViews()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val appWidgetId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: -1

        if (resultCode != RESULT_OK) {
            if (appWidgetId != -1) appWidgetHost.deleteAppWidgetId(appWidgetId)
            return
        }
        if (appWidgetId == -1) return

        when (requestCode) {
            REQUEST_PICK_APPWIDGET -> {
                val info = appWidgetManager.getAppWidgetInfo(appWidgetId)
                if (info?.configure != null) {
                    val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = info.configure
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    }
                    startActivityForResult(intent, REQUEST_CREATE_APPWIDGET)
                } else {
                    saveAndAttachWidget(pendingSlotIndex, appWidgetId)
                }
            }
            REQUEST_CREATE_APPWIDGET -> {
                saveAndAttachWidget(pendingSlotIndex, appWidgetId)
            }
        }
    }

    private fun saveAndAttachWidget(slotIndex: Int, appWidgetId: Int) {
        if (slotIndex !in slots.indices) return
        removeWidgetFromSlot(slotIndex)
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_WIDGET_PREFIX + slotIndex, appWidgetId)
            .apply()
        attachWidgetView(slotIndex, appWidgetId)
    }

    private fun restoreSavedWidgets() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        slots.forEach { slot ->
            val savedId = prefs.getInt(KEY_WIDGET_PREFIX + slot.index, -1)
            if (savedId != -1) {
                attachWidgetView(slot.index, savedId)
            }
        }
    }

    private fun attachWidgetView(slotIndex: Int, appWidgetId: Int) {
        val info = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return
        val hostView = appWidgetHost.createView(this, appWidgetId, info)
        hostView.setAppWidget(appWidgetId, info)
        slots[slotIndex].host.apply {
            removeAllViews()
            addView(hostView)
        }
    }

    private fun openAppsDrawer() {
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map {
                AppEntry(
                    label = it.loadLabel(packageManager).toString(),
                    packageName = it.activityInfo.packageName,
                    icon = it.loadIcon(packageManager)
                )
            }
            .sortedBy { it.label.lowercase() }

        appsGrid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = apps.size
            override fun getItem(position: Int): Any = apps[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(this@MainActivity)
                    .inflate(R.layout.item_app, parent, false)
                val app = apps[position]
                view.findViewById<ImageView>(R.id.appIcon).setImageDrawable(app.icon)
                view.findViewById<TextView>(R.id.appName).text = app.label
                return view
            }
        }

        appsGrid.setOnItemClickListener { _, _, position, _ ->
            val pkg = apps[position].packageName
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                appsOverlay.visibility = View.GONE
                startActivity(it)
            }
        }

        appsOverlay.visibility = View.VISIBLE
    }

    private fun startGpsTracking() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            tvGpsStatus.text = "GPS: нет доступа"
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
                REQUEST_LOCATION_PERMISSION
            )
            return
        }
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                tvGpsStatus.text = "GPS: активен"
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1f,
                    this
                )
            } else {
                tvGpsStatus.text = "GPS: выключен"
            }
        } catch (_: Exception) {
            tvGpsStatus.text = "GPS: ошибка"
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION_PERMISSION &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startGpsTracking()
        }
    }

    override fun onLocationChanged(location: Location) {
        val kmh = (location.speed * 3.6f).roundToInt()
        tvSpeed.text = kmh.toString()
        tvGpsStatus.text = "GPS: OK"
    }

    override fun onStart() {
        super.onStart()
        appWidgetHost.startListening()
    }

    override fun onResume() {
        super.onResume()
        startGpsTracking()
    }

    override fun onPause() {
        super.onPause()
        locationManager.removeUpdates(this)
    }

    override fun onStop() {
        super.onStop()
        appWidgetHost.stopListening()
    }

    override fun onBackPressed() {
        if (appsOverlay.visibility == View.VISIBLE) {
            appsOverlay.visibility = View.GONE
        } else if (isEditMode) {
            toggleEditMode()
        }
    }
}
