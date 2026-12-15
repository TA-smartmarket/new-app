// Aplikasi pelanggan: akun, katalog dan riwayat memakai API; fitur lain menunggu integrasi server.
package com.smartmarket.kiosk

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

// Menjaga sesi selama activity dibuat ulang, misalnya saat kamera mengubah orientasi.
class CustomerSession : ViewModel() {
    var token: String? = null
    var name: String = ""
    var page: String = "Products"
    var screen: String = "Products"
}

class CustomerActivity : AppCompatActivity() {
    private val ink = Color.rgb(20, 56, 60)
    private val teal = Color.rgb(0, 117, 111)
    private val muted = Color.rgb(80, 106, 103)
    private val pale = Color.rgb(226, 243, 234)
    private val client = OkHttpClient()
    private val session by lazy { ViewModelProvider(this)[CustomerSession::class.java] }
    private var token: String?
        get() = session.token
        set(value) { session.token = value }
    private var name: String
        get() = session.name
        set(value) { session.name = value }
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var navigation: LinearLayout
    private var page: String
        get() = session.page
        set(value) { session.page = value }
    private val productImages = android.util.LruCache<String, android.graphics.Bitmap>(12)
    private val refreshHandler = Handler(Looper.getMainLooper())
    private var pageGeneration = 0
    private val qrScanner = registerForActivityResult(ScanContract()) { result ->
        val payload = result.contents ?: return@registerForActivityResult
        val parts = payload.split(':')
        if (parts.size != 4 || parts[0] != "smartmarket" || parts[1] != "1" || !parts[2].matches(Regex("[A-Za-z0-9_-]{43}")) || !parts[3].matches(Regex("[A-Za-z0-9_-]{43}"))) {
            Toast.makeText(this, "This is not a valid trolley QR code.", Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Connect this trolley?")
            .setMessage("The trolley will use your signed-in account. Only scan the QR shown on your trolley.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Connect") { _, _ ->
                request("/api/pairing/approve", JSONObject().put("id",parts[2]).put("phone_code",parts[3])) { data,error ->
                    Toast.makeText(this, if(data != null) "Request approved. Check the trolley screen to finish connecting." else error ?: "Unable to connect trolley.", Toast.LENGTH_LONG).show()
                    if (data != null) showCart()
                }
            }.show()
    }
    private val prefs by lazy { getSharedPreferences("customer_settings", MODE_PRIVATE) }
    private val base: String get() = prefs.getString("server", "https://103-155-224-184.sslip.io")!!.trimEnd('/')

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shell()
        when (session.screen) {
            "Welcome back" -> showAuth(false)
            "Create account" -> showAuth(true)
            "Server settings" -> showServer()
            else -> when (page) { "Cart" -> showCart(); "History" -> showHistory(); "Account" -> showAccount(); else -> showProducts() }
        }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, radius: Int = 16) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun text(value: String, size: Float = 16f, bold: Boolean = false): TextView = TextView(this).apply {
        text = value; textSize = size; setTextColor(ink); if (bold) setTypeface(null, Typeface.BOLD); setLineSpacing(dp(2).toFloat(), 1f)
    }
    private fun button(label: String, secondary: Boolean = false, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
        setTextColor(if (secondary) teal else Color.WHITE); minHeight = dp(52); setPadding(dp(20),dp(12),dp(20),dp(12))
        val baseShape = shape(if (secondary) Color.WHITE else teal, 12).apply { if (secondary) setStroke(dp(1), Color.rgb(163, 202, 190)) }
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), baseShape, null)
        isClickable = true; isFocusable = true; setOnClickListener { action() }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        }
    }
    private fun shell() {
        window.statusBarColor = Color.rgb(246, 250, 249)
        window.navigationBarColor = Color.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(246,250,249)) }
        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(20), dp(22), dp(32)) }
        scroll.addView(content); root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        navigation = LinearLayout(this).apply { gravity = Gravity.CENTER; setBackgroundColor(Color.WHITE); setPadding(dp(8), dp(5), dp(8), dp(7)); elevation = dp(8).toFloat() }
        listOf("Products" to { showProducts() }, "Cart" to { showCart() }, "History" to { showHistory() }, "Account" to { showAccount() }).forEach { (label, action) ->
            val icon = when(label) { "Products" -> R.drawable.nav_products; "Cart" -> R.drawable.nav_cart; "History" -> R.drawable.nav_history; else -> R.drawable.nav_account }
            navigation.addView(TextView(this).apply {
                text = label; tag = label; gravity = Gravity.CENTER; textSize = 11f; minHeight = dp(56); compoundDrawablePadding = dp(2); setPadding(0,dp(4),0,dp(4))
                val drawable = androidx.core.content.ContextCompat.getDrawable(this@CustomerActivity, icon)?.mutate()
                drawable?.setBounds(0, 0, dp(20), dp(20)); setCompoundDrawables(null, drawable, null, null)
                isClickable = true; isFocusable = true; contentDescription = label; setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(navigation); setContentView(root)
    }
    private fun clear(title: String, description: String) {
        pageGeneration++
        refreshHandler.removeCallbacksAndMessages(null)
        session.screen = title
        page = when(title) { "Your cart" -> "Cart"; "Shopping history" -> "History"; "Welcome back", "Create account", "Server settings" -> "Account"; else -> title }
        for (i in 0 until navigation.childCount) (navigation.getChildAt(i) as TextView).apply {
            val selected = tag == page; setTextColor(if(selected) teal else muted); setTypeface(null, if(selected) Typeface.BOLD else Typeface.NORMAL)
            compoundDrawables[1]?.setTint(if(selected) teal else muted)
            background = shape(if(selected) pale else Color.WHITE, 12); isSelected = selected
        }
        content.removeAllViews()
        val brand = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        brand.addView(ImageView(this).apply { setImageResource(R.drawable.logo_smart_market); scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = null }, LinearLayout.LayoutParams(dp(42),dp(42)))
        val identity = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        identity.addView(text("SMART MARKET", 13f, true).apply { letterSpacing = .06f })
        identity.addView(text("Your shopping companion", 11f).apply { setTextColor(muted) })
        brand.addView(identity)
        content.addView(brand); space(20)
        content.addView(text(title, 27f, true)); space(6); content.addView(text(description, 15f).apply { setTextColor(muted) }); space(24)
    }
    private fun space(height: Int = 12) { content.addView(View(this), LinearLayout.LayoutParams(1, dp(height))) }
    private fun card(title: String, details: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18),dp(18),dp(18),dp(18)); background = shape(Color.WHITE, 16); elevation = dp(2).toFloat() }
        box.addView(text(title, 17f, true)); box.addView(text(details, 14f).apply { setTextColor(muted); setPadding(0,dp(6),0,0) }); content.addView(box); space()
    }
    private fun input(hintText: String, secret: Boolean = false): EditText {
        content.addView(text(hintText, 14f, true)); space(6)
        return EditText(this).apply {
        hint = hintText; textSize = 16f; setSingleLine(); minHeight = dp(52); setPadding(dp(14),0,dp(14),0); background = shape(Color.WHITE, 12); setTextColor(ink); setHintTextColor(muted)
        inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        content.addView(this); space(16)
        }
    }
    private fun request(path: String, body: JSONObject? = null, done: (String?, String?) -> Unit) {
        val url = base + path
        if (!url.startsWith("https://")) { done(null, "Use an HTTPS server address."); return }
        val requestToken = token
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val builder = Request.Builder().url(url)
                    requestToken?.let { builder.header("Authorization", "Bearer $it") }
                    if (body != null) builder.post(body.toString().toRequestBody("application/json".toMediaType()))
                    client.newCall(builder.build()).execute().use { response ->
                        val data = response.body?.string().orEmpty()
                        if (response.isSuccessful) Pair(data, null)
                        else if (response.code == 401 && requestToken != null) Pair(null, "SESSION_EXPIRED")
                        else if (response.code == 401 && path == "/api/login") Pair(null, "Username or password is incorrect. Please try again.")
                        else if (response.code == 409 && path == "/api/register") Pair(null, "That username is already in use. Try another one.")
                        else Pair(null, "The shop server could not complete this request (${response.code}). Please try again.")
                    }
                } catch (e: Exception) { Pair(null, "Cannot connect to the server. Check the server address and network.") }
            }
            if (result.second == "SESSION_EXPIRED") {
                // Hanya keluarkan sesi yang ditolak, bukan sesi baru yang mungkin sudah dibuat.
                if (token == requestToken) {
                    token = null
                    name = ""
                    showAuth(false)
                    Toast.makeText(this@CustomerActivity, "Your session expired. Please sign in again.", Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            done(result.first, result.second)
        }
    }
    // Foto dibatasi ke alamat produk di server toko, lalu disimpan sementara di memori.
    private fun productCard(product: JSONObject, container: LinearLayout) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(12), dp(14), dp(12)); background = shape(Color.WHITE, 18); elevation = dp(2).toFloat() }
        val photo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; background = shape(pale, 12); contentDescription = "Product image unavailable"; setPadding(dp(16), dp(16), dp(16), dp(16)); setImageResource(android.R.drawable.ic_menu_gallery); imageTintList = ColorStateList.valueOf(muted) }
        row.addView(photo, LinearLayout.LayoutParams(dp(76), dp(76)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        info.addView(text(product.optString("product_name", "Product"), 16f, true))
        info.addView(text(money(product.optLong("price")), 16f, true).apply { setTextColor(teal); setPadding(0, dp(4), 0, 0) })
        info.addView(text("Stock: ${product.optInt("stock")}", 12f).apply { setTextColor(muted); setPadding(0, dp(2), 0, 0) })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f)); container.addView(row)
        container.addView(View(this), LinearLayout.LayoutParams(1, dp(10)))
        val imagePath = product.optString("image_url", "")
        if (!imagePath.matches(Regex("/api/product-images/[0-9]+(\\?v=[0-9]+)?"))) return
        val url = base + imagePath
        productImages.get(url)?.let { photo.imageTintList = null; photo.setPadding(dp(6),dp(6),dp(6),dp(6)); photo.contentDescription = product.optString("product_name"); photo.setImageBitmap(it); return }
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try { client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.byteStream()?.use { BitmapFactory.decodeStream(it) }
                } } catch (_: Exception) { null }
            }
            if (bitmap != null) { productImages.put(url, bitmap); if (photo.isAttachedToWindow) { photo.imageTintList = null; photo.setPadding(dp(6),dp(6),dp(6),dp(6)); photo.contentDescription = product.optString("product_name"); photo.setImageBitmap(bitmap) } }
        }
    }
    private fun showProducts() {
        clear("Products", "Browse products available from the shop server.")
        if (token == null) {
            card("Welcome to Smart Market", "Sign in to explore products and connect your trolley.")
            content.addView(button("Sign in") { showAuth(false) })
            space(10)
            content.addView(button("Create account", secondary = true) { showAuth(true) })
            return
        }
        val search = EditText(this).apply {
            hint = "Search products"; textSize = 16f; setSingleLine(); minHeight = dp(52); setPadding(dp(16),0,dp(16),0)
            background = shape(Color.WHITE, 12).apply { setStroke(dp(1), Color.rgb(208, 226, 217)) }; setTextColor(ink); setHintTextColor(muted)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search_catalog, 0, 0, 0); compoundDrawablePadding = dp(10)
            inputType = InputType.TYPE_CLASS_TEXT; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        content.addView(search); space(18)
        val status = text("Loading products...", 14f).apply { setTextColor(muted); setPadding(0,0,0,dp(8)) }; content.addView(status)
        val productList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; content.addView(productList)
        val items = mutableListOf<JSONObject>()
        fun showMatches() {
            if (status.parent == null) return
            productList.removeAllViews()
            val term = search.text.toString().trim()
            val matches = items.filter { it.optString("product_name").contains(term, ignoreCase = true) }
            status.text = when { items.isEmpty() -> "No products are available yet."; matches.isEmpty() -> "No products match your search."; matches.size == 1 -> "1 product"; else -> "${matches.size} products" }
            matches.forEach { productCard(it, productList) }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (items.isNotEmpty()) showMatches() }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        request("/api/catalog") { data, error ->
            if (status.parent == null) return@request
            status.text = error ?: ""
            if (error != null) { space(16); content.addView(button("Try again") { showProducts() }) }
            if (data != null) try {
                val list = JSONArray(data)
                for (i in 0 until list.length()) items.add(list.getJSONObject(i))
                showMatches()
            } catch (e: Exception) { status.text = "The product data could not be read." }
        }
    }
    private fun showCart() {
        clear("Your cart", "Your trolley items will appear here when your account is connected to a trolley.")
        if (token == null) { card("Sign in to view your cart", "Use the same account as your trolley."); content.addView(button("Sign in") { showAuth(false) }); return }
        content.addView(button("Scan trolley QR") { qrScanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Scan the QR on your trolley").setBeepEnabled(false)) }); space(16)
        val area = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; content.addView(area)
        val generation = pageGeneration
        fun loadCart() {
            request("/api/trolleys") { data, error ->
                if (generation != pageGeneration) return@request
                if (data == null) { area.removeAllViews(); area.addView(text(error ?: "Unable to load trolley.", 15f)); refreshHandler.postDelayed({ loadCart() }, 5000); return@request }
                val trolley = try { val list = JSONArray(data); (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { !it.isNull("my_session") && it.optString("my_session").isNotBlank() } } catch (_: Exception) { null }
                if (trolley == null) { area.removeAllViews(); area.addView(text("No active trolley for this account. Connect a trolley to begin.", 15f)); refreshHandler.postDelayed({ loadCart() }, 5000); return@request }
                val session = trolley.optString("my_session")
                if (!session.matches(Regex("[a-fA-F0-9]{32}"))) { area.removeAllViews(); area.addView(text("Invalid trolley session.", 15f)); return@request }
                request("/api/sessions/$session") { body, cartError ->
                    if (generation != pageGeneration) return@request
                    area.removeAllViews()
                    if (body == null) area.addView(text(cartError ?: "Unable to load cart.", 15f))
                    else try {
                        val cart = JSONObject(body); val items = cart.getJSONArray("items")
                        area.addView(text("Trolley ${trolley.optString("id")}", 16f, true))
                        if (items.length() == 0) area.addView(text("Your trolley is empty.", 15f))
                        for (i in 0 until items.length()) { val item = items.getJSONObject(i); area.addView(text("${item.optString("name")}   ${money(item.optLong("price_idr"))}", 16f).apply { setPadding(0,dp(12),0,dp(12)) }) }
                        area.addView(text("Total  ${money(cart.optLong("total_idr"))}", 18f, true).apply { setPadding(0,dp(16),0,0) })
                    } catch (_: Exception) { area.addView(text("Cart data could not be read.", 15f)) }
                    refreshHandler.postDelayed({ loadCart() }, 5000)
                }
            }
        }
        area.addView(text("Loading trolley...", 15f)); loadCart()
    }
    private fun money(value: Long): String = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply { maximumFractionDigits = 0 }.format(value)
    private fun showHistory() {
        clear("Shopping history", "Review orders from your account.")
        if (token == null) { card("Sign in to see your orders", "Your history is linked to your account."); content.addView(button("Sign in") { showAuth(false) }); return }
        val status = text("Loading orders...", 15f); content.addView(status)
        request("/api/payments") { data, error ->
            if (status.parent == null) return@request
            status.text = error ?: ""
            if (data != null) try {
                val list = JSONArray(data); if (list.length() == 0) status.text = "No orders yet."
                for (i in 0 until list.length()) { val order = list.getJSONObject(i); card("Order ${order.optString("id").takeLast(8)}", "${order.optString("created_at").take(10)}  •  ${money(order.optLong("total_idr"))}  •  ${order.optString("status")}") }
            } catch (_: Exception) { status.text = "The order data could not be read." }
        }
    }
    private fun showAccount() {
        clear("Account", if (token == null) "Sign in to access your account." else "Signed in as $name")
        if (token == null) { content.addView(button("Sign in") { showAuth(false) }); space(10); content.addView(button("Create account", secondary = true) { showAuth(true) }) }
        else content.addView(button("Sign out") { token = null; name = ""; showAccount() })
        space(16); card("Payment methods", "Card and debit payment setup will be available after a secure payment provider is connected. Do not enter card details here.")
        content.addView(button("Server settings", secondary = true) { showServer() })
    }
    private fun showAuth(register: Boolean) {
        clear(if (register) "Create account" else "Welcome back", if (register) "Choose a username and a password of at least 8 characters." else "Sign in to see your shopping history and connect a trolley.")
        val username = input("Username"); val password = input("Password", true)
        val message = text("", 14f).apply { setTextColor(muted) }; content.addView(message)
        lateinit var submit: TextView
        submit = button(if (register) "Create account" else "Sign in") {
            if (username.text.toString().trim().isEmpty() || password.text.isEmpty()) {
                message.text = "Enter your username and password."
                return@button
            }
            if (register && password.text.length < 8) {
                message.text = "Use a password with at least 8 characters."
                return@button
            }
            val body = JSONObject().put("username", username.text.toString().trim()).put("password", password.text.toString())
            message.text = "Connecting..."; submit.isEnabled = false; submit.alpha = .6f
            request(if (register) "/api/register" else "/api/login", body) { data, error ->
                submit.isEnabled = true; submit.alpha = 1f
                if (data == null) message.text = error else if (register) { password.text.clear(); showAuth(false); Toast.makeText(this, "Account created. Please sign in.", Toast.LENGTH_LONG).show() } else try { val result = JSONObject(data); token = result.getString("token"); name = result.optString("name", username.text.toString()); password.text.clear(); showAccount() } catch (e: Exception) { message.text = "The sign-in response could not be read." }
            }
        }
        content.addView(submit); space(10)
        content.addView(button(if (register) "Already have an account? Sign in" else "New here? Create an account", secondary = true) { showAuth(!register) })
    }
    private fun showServer() {
        clear("Server settings", "Enter the HTTPS address of the customer API server.")
        val address = input("HTTPS server address"); address.setText(base)
        content.addView(button("Save server") { val value = address.text.toString().trim().trimEnd('/'); if (value.startsWith("https://")) { prefs.edit().putString("server", value).apply(); token = null; showAccount() } else Toast.makeText(this, "HTTPS is required", Toast.LENGTH_LONG).show() })
    }
    override fun onDestroy() { refreshHandler.removeCallbacksAndMessages(null); super.onDestroy() }
}
