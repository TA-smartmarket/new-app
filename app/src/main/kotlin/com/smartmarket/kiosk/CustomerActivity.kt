// Aplikasi pelanggan: akun, katalog dan riwayat memakai API; fitur lain menunggu integrasi server.
package com.smartmarket.kiosk

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ConcatAdapter
import com.smartmarket.kiosk.databinding.ItemCompanionProductBinding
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
    var page: String = "Home"
    var screen: String = "Home"
    var validated = false
    var searchQuery = ""
    var searchPreset: Int? = null
    var categoryFilter: String? = null
}

class CustomerActivity : AppCompatActivity() {
    private val ink by lazy { getColor(R.color.sm_text) }
    private val teal by lazy { getColor(R.color.sm_green) }
    private val muted by lazy { getColor(R.color.sm_muted) }
    private val pale by lazy { getColor(R.color.sm_green_light) }
    private val secureSession by lazy { SecureCustomerSession(this) }
    private var carousel: CompanionCarousel? = null
    private var searchQuery: String
        get() = session.searchQuery
        set(value) { session.searchQuery = value }
    private var searchPreset: Int?
        get() = session.searchPreset
        set(value) { session.searchPreset = value }
    private var catalogAnimated = false
    private fun motionEnabled() = android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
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
    private lateinit var scroll: ScrollView
    private var catalogRecycler: RecyclerView? = null
    private var page: String
        get() = session.page
        set(value) { session.page = value }
    private val refreshHandler = Handler(Looper.getMainLooper())
    private var pageGeneration = 0
    private val qrScanner = registerForActivityResult(ScanContract()) { result ->
        if(token == null) return@registerForActivityResult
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
                Toast.makeText(this, "Connecting trolley...", Toast.LENGTH_SHORT).show()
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
        if (token != null && session.validated) {
            when (page) { "Cart" -> showCart(); "History" -> showHistory(); "Account" -> showAccount(); else -> showProducts() }
        } else restoreSession()
    }
    private fun restoreSession(){
        val saved=secureSession.read(base)
        if(saved==null){showAuth(false);return}
        clear("Welcome back", "Checking your saved session...")
        content.addView(ProgressBar(this),LinearLayout.LayoutParams(dp(40),dp(40)).apply{gravity=Gravity.CENTER})
        token=saved.token; name=saved.name
        request("/api/trolleys") { data,error ->
            if(data!=null) {session.validated=true;showProducts()}
            else { token=null; name=""; clear("Connection unavailable", error?:"Unable to check your session."); content.addView(button("Try again"){restoreSession()});space(8);content.addView(button("Sign in with another account",true){secureSession.clear();showAuth(false)}) }
        }
    }
    private fun clearSession(){secureSession.clear();session.validated=false;token=null;name="";searchQuery="";searchPreset=null;catalogAnimated=false;session.categoryFilter=null}
    override fun onResume(){super.onResume();if (carousel?.isAttachedToWindow == true) carousel?.start()}
    override fun onPause(){carousel?.stop();super.onPause()}
    override fun onBackPressed(){
        if(token==null||!session.validated){if(session.screen=="Create account")showAuth(false) else finish();return}
        if(page!="Home")showProducts() else super.onBackPressed()
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, radius: Int = 12) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun text(value: String, size: Float = 16f, bold: Boolean = false): TextView = TextView(this).apply {
        text = value; textSize = size; setTextColor(ink); if (bold) setTypeface(null, Typeface.BOLD); setLineSpacing(dp(2).toFloat(), 1f)
    }
    private fun button(label: String, secondary: Boolean = false, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
        setTextColor(if (secondary) teal else Color.WHITE); minHeight = resources.getDimensionPixelSize(R.dimen.companion_button_height); setPadding(dp(16),dp(12),dp(16),dp(12))
        val baseShape = shape(if (secondary) Color.WHITE else teal, 12).apply { if (secondary) setStroke(dp(1), Color.rgb(163, 202, 190)) }
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), baseShape, null)
        isClickable = true; isFocusable = true; setOnClickListener { action() }
        setOnTouchListener { v,event ->
            if(motionEnabled()) when(event.actionMasked){android.view.MotionEvent.ACTION_DOWN->v.animate().scaleX(.96f).scaleY(.96f).setDuration(110).start();android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL->v.animate().scaleX(1f).scaleY(1f).setDuration(130).start()}
            false
        }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        }
    }
    private fun shell() {
        window.statusBarColor = getColor(R.color.sm_bg)
        window.navigationBarColor = Color.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(getColor(R.color.sm_bg)) }
        scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(32)) }
        scroll.addView(content); root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        navigation = LinearLayout(this).apply { gravity = Gravity.CENTER; setBackgroundColor(Color.WHITE); setPadding(dp(8), dp(5), dp(8), dp(7)); elevation = dp(8).toFloat() }
        listOf("Home" to { showProducts() }, "Cart" to { showCart() }, "History" to { showHistory() }, "Account" to { showAccount() }).forEach { (label, action) ->
            val icon = when(label) { "Home" -> R.drawable.nav_home; "Cart" -> R.drawable.nav_cart; "History" -> R.drawable.nav_history; else -> R.drawable.nav_account }
            navigation.addView(TextView(this).apply {
                text = label; tag = label; gravity = Gravity.CENTER; textSize = 11f; minHeight = dp(56); compoundDrawablePadding = dp(2); setPadding(0,dp(4),0,dp(4))
                val drawable = androidx.core.content.ContextCompat.getDrawable(this@CustomerActivity, icon)?.mutate()
                drawable?.setBounds(0, 0, dp(20), dp(20)); setCompoundDrawables(null, drawable, null, null)
                isClickable = true; isFocusable = true; contentDescription = label; setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(navigation); setContentView(root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root){v,insets->
            val bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            val ime=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left,bars.top,bars.right,maxOf(bars.bottom,ime.bottom));insets
        }
    }
    private fun clear(title: String, description: String) {
        carousel?.stop(); carousel=null
        pageGeneration++
        refreshHandler.removeCallbacksAndMessages(null)
        session.screen = title
        page = when(title) { "Your cart" -> "Cart"; "Shopping history" -> "History"; "Welcome back", "Create account", "Server settings" -> "Account"; else -> title }
        navigation.visibility=if(token!=null && session.validated && title !in listOf("Welcome back","Create account","Connection unavailable")) View.VISIBLE else View.GONE
        for (i in 0 until navigation.childCount) (navigation.getChildAt(i) as TextView).apply {
            val selected = tag == page; setTextColor(if(selected) teal else muted); setTypeface(null, if(selected) Typeface.BOLD else Typeface.NORMAL)
            compoundDrawables[1]?.setTint(if(selected) teal else muted)
            background = shape(if(selected) pale else Color.WHITE, 12); isSelected = selected
        }
        catalogRecycler?.let { recycler ->
            recycler.adapter = null
            (content.parent as? ViewGroup)?.removeView(content)
            root.removeView(recycler)
            scroll.addView(content)
            scroll.visibility = View.VISIBLE
            catalogRecycler = null
        }
        content.setPadding(dp(16), dp(16), dp(16), dp(32))
        content.removeAllViews()
        scroll.scrollTo(0,0)
        if(motionEnabled()){content.alpha=.75f;content.animate().alpha(1f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()}
        val brand = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        brand.addView(ImageView(this).apply { setImageResource(R.drawable.logo_smart_market); scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = null }, LinearLayout.LayoutParams(dp(42),dp(42)))
        val identity = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        identity.addView(text("SMART MARKET", 13f, true).apply { letterSpacing = .06f })
        identity.addView(text("Your shopping companion", 11f).apply { setTextColor(muted) })
        brand.addView(identity)
        content.addView(brand); space(20)
        content.addView(text(title, 28f, true)); space(6); content.addView(text(description, 15f).apply { setTextColor(muted) }); space(24)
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
                        else if (response.code == 401 && path == "/api/login") Pair(null, "Email or password is incorrect. Please try again.")
                        else if (response.code == 409 && path == "/api/register") Pair(null, "An account with this email already exists.")
                        else if (response.code == 429) Pair(null, "Too many attempts. Please wait 15 minutes and try again.")
                        else Pair(null, "The shop server could not complete this request (${response.code}). Please try again.")
                    }
                } catch (e: Exception) { Pair(null, "Cannot connect to the server. Check the server address and network.") }
            }
            if (result.second == "SESSION_EXPIRED") {
                // Hanya keluarkan sesi yang ditolak, bukan sesi baru yang mungkin sudah dibuat.
                if (token == requestToken) {
                    clearSession()
                    showAuth(false)
                    Toast.makeText(this@CustomerActivity, "Your session expired. Please sign in again.", Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            if(requestToken!=null && token!=requestToken)return@launch
            done(result.first, result.second)
        }
    }
    // Halaman detail memakai data katalog yang sama dan mempertahankan posisi scroll Home.
    private fun showProductDetails(product: CatalogProduct) {
        val binding = ItemCompanionProductBinding.inflate(layoutInflater)
        bindCatalogCard(binding, product, base, listOf(product))
        binding.root.isClickable = false
        binding.root.isFocusable = false
        binding.productName.maxLines = Int.MAX_VALUE
        binding.productName.minLines = 1
        binding.productName.textSize = 22f
        binding.productPrice.textSize = 26f
        binding.productCategory.textSize = 14f
        binding.productSize.textSize = 14f
        binding.productStock.textSize = 14f
        val detailScroll = ScrollView(this).apply { addView(binding.root); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Product details").setView(detailScroll).setPositiveButton("Close", null).create()
        if (motionEnabled()) dialog.window?.setWindowAnimations(R.style.CompanionProductDetailAnimation)
        dialog.show()
    }

    private fun showProducts() {
        if(token==null||!session.validated){showAuth(false);return}
        clear("Home", "Find your everyday favourites.")
        carousel=CompanionCarousel(this){index->
            when(index){
                0,1->{searchPreset=index;searchQuery="";session.categoryFilter=null;showProducts()}
                else->androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Smart Trolley").setMessage("Open Cart and scan the QR on your trolley to connect your account. Your scanned items will appear in the basket.").setPositiveButton("Open cart"){_,_->showCart()}.setNegativeButton("Close",null).show()
            }
        }.also{content.addView(it,LinearLayout.LayoutParams(-1,-2))}
        space(8)
        content.addView(button("Scan trolley QR",true){qrScanner.launch(ScanOptions().setCaptureActivity(PortraitCaptureActivity::class.java).setOrientationLocked(true).setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Scan the QR on your trolley").setBeepEnabled(false))});space(16)
        val search = EditText(this).apply {
            hint = "Search products"; textSize = 16f; setSingleLine(); minHeight = dp(52); setPadding(dp(16),0,dp(16),0)
            background = shape(Color.WHITE, 12).apply { setStroke(dp(1), Color.rgb(208, 226, 217)) }; setTextColor(ink); setHintTextColor(muted)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search_catalog, 0, 0, 0); compoundDrawablePadding = dp(10)
            inputType = InputType.TYPE_CLASS_TEXT; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setText(searchQuery)
        }
        content.addView(search); space(8)
        val filters = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        content.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(filters) })
        space(12)
        val status = text("Loading products...", 14f).apply { setTextColor(muted); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        content.addView(status)
        val retry = button("Try again", true) { showProducts() }.apply { visibility = View.GONE }
        content.addView(retry)
        content.setPadding(dp(4), dp(16), dp(4), dp(8))
        val generation = pageGeneration
        val headerView = content
        scroll.removeView(headerView)
        scroll.visibility = View.GONE
        val header = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 1
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val container = FrameLayout(parent.context).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) }
                return object : RecyclerView.ViewHolder(container) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                (headerView.parent as? ViewGroup)?.removeView(headerView)
                (holder.itemView as FrameLayout).addView(headerView, FrameLayout.LayoutParams(-1, -2))
            }
            override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) { if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) carousel?.start() }
            override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) { carousel?.stop() }
        }
        val adapter = CatalogAdapter(base, ::motionEnabled, ::showProductDetails).apply { animateInitial = !catalogAnimated }
        val skeleton = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 4
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val box = LinearLayout(this@CustomerActivity).apply {
                    orientation = LinearLayout.VERTICAL; background = shape(Color.WHITE, 12)
                    setPadding(dp(8), dp(8), dp(8), dp(8)); layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(dp(4),dp(4),dp(4),dp(4)) }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    listOf(128, 16, 16, 22, 48).forEach { height ->
                        addView(View(context).apply { background = shape(getColor(R.color.sm_divider), 6) }, LinearLayout.LayoutParams(-1, dp(height)).apply { bottomMargin = dp(8) })
                    }
                }
                return object : RecyclerView.ViewHolder(box) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
        }
        val combined = ConcatAdapter(header, skeleton, adapter)
        val columns = 2
        val grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(context, columns).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) = if (position == 0) columns else 1
                }
            }
            setPadding(dp(8), 0, dp(8), dp(16)); clipToPadding = false
            isVerticalScrollBarEnabled = false
            itemAnimator = null
            this.adapter = combined
        }
        catalogRecycler = grid
        root.addView(grid, 0, LinearLayout.LayoutParams(-1, 0, 1f))
        val items = mutableListOf<CatalogProduct>()
        var loaded = false
        fun showMatches() {
            if (!loaded || generation != pageGeneration) return
            val term = search.text.toString().trim()
            val words=when(searchPreset){0->listOf("fruit","vegetable","buah","sayur","apel","jeruk","wortel","tomat","brokoli","alpukat");1->listOf("rice","beras","oil","minyak","sugar","gula","indomie","mie","noodle","tepung","kecap","garam");else->emptyList()}
            val matches = items.filter { item ->
                (item.name.contains(term, true) || item.category?.contains(term, true) == true) &&
                    (session.categoryFilter == null || session.categoryFilter == item.category) &&
                    (words.isEmpty() || words.any { item.name.contains(it, true) || item.category?.contains(it, true) == true })
            }
            status.text = when { items.isEmpty() -> "No products are available yet."; matches.isEmpty() -> "No products match your search."; matches.size == 1 -> "1 product"; else -> "${matches.size} products" }
            adapter.submitList(matches)
        }
        fun updateFilters() {
            filters.removeAllViews()
            val categories = listOf<String?>(null) + items.mapNotNull { it.category }.distinct().sorted()
            categories.forEach { category ->
                val selected = category == session.categoryFilter && searchPreset == null
                val chip = button(category ?: "All products", !selected) {
                    session.categoryFilter = category; searchPreset = null
                    adapter.animateInitial = false; showMatches(); updateFilters()
                }.apply { isSelected = selected; textSize = 13f }
                filters.addView(chip, LinearLayout.LayoutParams(-2,dp(48)).apply { marginEnd=dp(8) })
            }
            if (searchPreset != null) filters.addView(button(if (searchPreset == 0) "Fresh produce" else "Pantry essentials") { searchPreset=null;showMatches();updateFilters() }, LinearLayout.LayoutParams(-2,dp(48)))
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery=s.toString(); searchPreset=null; adapter.animateInitial=false; showMatches(); updateFilters()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        search.setOnEditorActionListener { _, action, _ ->
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) false else {
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
                search.clearFocus(); true
            }
        }
        updateFilters()
        request("/api/catalog") { data, error ->
            if (generation != pageGeneration) return@request
            combined.removeAdapter(skeleton)
            if (data == null) { status.text = error ?: "Unable to load products."; retry.visibility = View.VISIBLE; return@request }
            try {
                val list = JSONArray(data)
                for (i in 0 until list.length()) items.add(CatalogProduct.fromJson(list.getJSONObject(i)))
                if (session.categoryFilter != null && items.none { it.category == session.categoryFilter }) session.categoryFilter = null
                adapter.catalog = items.toList()
                loaded = true; updateFilters(); showMatches(); catalogAnimated = true
            } catch (_: Exception) { status.text = "The product data could not be read."; retry.visibility = View.VISIBLE }
        }
    }
    private fun showCart() {
        clear("Your cart", "Your trolley items will appear here when your account is connected to a trolley.")
        if (token == null) { card("Sign in to view your cart", "Use the same account as your trolley."); content.addView(button("Sign in") { showAuth(false) }); return }
        content.addView(button("Scan trolley QR") { qrScanner.launch(ScanOptions().setCaptureActivity(PortraitCaptureActivity::class.java).setOrientationLocked(true).setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Scan the QR on your trolley").setBeepEnabled(false)) }); space(16)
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
                        for (i in 0 until items.length()) { val item = items.getJSONObject(i); area.addView(text("${item.optString("name")}   ${money(item.optLong("price_idr"))}", 16f).apply { text=highlightPrice(text.toString(),money(item.optLong("price_idr")));setPadding(0,dp(12),0,dp(12)) }) }
                        area.addView(text("Total  ${money(cart.optLong("total_idr"))}", 18f, true).apply { text=highlightPrice(text.toString(),money(cart.optLong("total_idr")));setPadding(0,dp(16),0,0) })
                    } catch (_: Exception) { area.addView(text("Cart data could not be read.", 15f)) }
                    refreshHandler.postDelayed({ loadCart() }, 5000)
                }
            }
        }
        area.addView(text("Loading trolley...", 15f)); loadCart()
    }
    private fun highlightPrice(label: String, amount: String): CharSequence {
        val start=label.lastIndexOf(amount)
        if(start<0)return label
        return android.text.SpannableString(label).apply {
            setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.sm_price)),start,start+amount.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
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
        else content.addView(button("Logout") { request("/api/logout",JSONObject()){_,_->};clearSession();showAuth(false) })
        space(16); card("Payment methods", "Card and debit payment setup will be available after a secure payment provider is connected. Do not enter card details here.")
        content.addView(button("Server settings", secondary = true) { showServer() })
    }
    private fun showAuth(register: Boolean) {
        clear(if (register) "Create account" else "Welcome back", if (register) "Create your Smart Market account." else "Sign in to start shopping.")
        val fullName=if(register)input("Full name") else null
        val email=input("Email address").apply{inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS}
        val phone=if(register)input("Phone number").apply{inputType=InputType.TYPE_CLASS_PHONE;hint="08... or +62..."} else null
        val password=input("Password",true)
        val confirm=if(register)input("Confirm password",true) else null
        val toggle=CheckBox(this).apply{text="Show password";setTextColor(ink);minHeight=dp(48);setOnCheckedChangeListener{_,checked->listOfNotNull(password,confirm).forEach{field->field.transformationMethod=if(checked)null else android.text.method.PasswordTransformationMethod.getInstance();field.setSelection(field.text.length)}}};content.addView(toggle)
        val message=text("",14f).apply{setTextColor(getColor(R.color.sm_error));accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE};content.addView(message)
        val loading=ProgressBar(this).apply{visibility=View.GONE};content.addView(loading,LinearLayout.LayoutParams(dp(32),dp(32)).apply{gravity=Gravity.CENTER})
        lateinit var submit:TextView
        submit=button(if(register)"Create Account" else "Login"){
            val address=email.text.toString().trim();val secret=password.text.toString();val validEmail=android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()
            if(address.isEmpty()||secret.isEmpty()){message.text="Enter your email address and password.";return@button}
            if(register&&(!validEmail||fullName!!.text.toString().trim().length !in 2..120)){message.text="Enter a valid full name and email address.";return@button}
            if(register&&!phone!!.text.toString().trim().matches(Regex("(?:\\+62|0)[0-9]{8,14}"))){message.text="Enter a valid Indonesian phone number.";return@button}
            if(register&&(secret.length !in 8..128||secret!=confirm!!.text.toString())){message.text="Use 8?128 characters and make sure the passwords match.";return@button}
            val body=JSONObject().put("password",secret)
            if(register){body.put("email",address).put("full_name",fullName!!.text.toString().trim()).put("phone",phone!!.text.toString().trim())}
            else if(validEmail)body.put("email",address) else body.put("username",address)
            message.text="";loading.visibility=View.VISIBLE;submit.isEnabled=false;submit.alpha=.6f
            val generation=pageGeneration
            request(if(register)"/api/register" else "/api/login",body){data,error->
                if(generation!=pageGeneration)return@request
                loading.visibility=View.GONE;submit.isEnabled=true;submit.alpha=1f
                if(data==null){message.text=error;return@request}
                if(register){password.text.clear();confirm?.text?.clear();showAuth(false);Toast.makeText(this,"Account created. Please sign in.",Toast.LENGTH_LONG).show();return@request}
                try{
                    val result=JSONObject(data)
                    if(result.optString("role")!="user"){message.text="Please sign in with a customer account.";return@request}
                    if(result.optBoolean("must_change_password")){message.text="Your password must be changed. Contact the store.";return@request}
                    val saved=SecureCustomerSession.Saved(result.getString("token"),result.optString("name",address),base)
                    secureSession.save(saved);token=saved.token;name=saved.name;session.validated=true;password.text.clear();showProducts();Toast.makeText(this,"Welcome, $name",Toast.LENGTH_SHORT).show()
                }catch(_:Exception){message.text="Could not securely save the session. Please try again."}
            }
        };content.addView(submit);space(8)
        content.addView(button(if(register)"Already have an account? Sign in" else "Don't have an account? Sign up",true){showAuth(!register)})
        if(!register){space(8);content.addView(text("Existing accounts can also use their username.",12f).apply{setTextColor(muted)})}
    }
    private fun showServer() {
        clear("Server settings", "Enter the HTTPS address of the customer API server.")
        val address = input("HTTPS server address"); address.setText(base)
        content.addView(button("Save server") { val value = address.text.toString().trim().trimEnd('/'); if (value.startsWith("https://")) { prefs.edit().putString("server", value).apply(); clearSession(); showAuth(false) } else Toast.makeText(this, "HTTPS is required", Toast.LENGTH_LONG).show() })
    }
    override fun onDestroy() { refreshHandler.removeCallbacksAndMessages(null); super.onDestroy() }
}
