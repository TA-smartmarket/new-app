package com.smartmarket.kiosk

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.smartmarket.kiosk.databinding.ItemCompanionProductBinding
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/** Data katalog pelanggan. Informasi opsional hanya berasal dari respons server. */
internal data class CatalogProduct(
    val id: String,
    val name: String,
    val price: Long?,
    val stock: Int?,
    val imagePath: String?,
    val category: String?,
    val size: String?,
    val originalPrice: Long?,
) {
    companion object {
        fun fromJson(item: JSONObject): CatalogProduct {
            fun field(key: String): String? = if (item.isNull(key)) null else item.optString(key).trim().takeIf { it.isNotEmpty() }
            fun amount(key: String): Long? = item.optString(key).toBigDecimalOrNull()?.let { value ->
                runCatching { value.longValueExact() }.getOrNull()?.takeIf { it >= 0 }
            }
            val price = amount("price")
            return CatalogProduct(
                item.getString("product_id"), item.getString("product_name"), price,
                field("stock")?.toIntOrNull()?.takeIf { it >= 0 },
                field("image_url")?.takeIf { it.matches(Regex("/api/product-images/[0-9]+(\\?v=[0-9]+)?")) },
                field("category"), field("weight") ?: field("volume") ?: field("weight_g")?.let { "$it g" } ?: field("volume_ml")?.let { "$it ml" },
                amount("original_price")?.takeIf { price != null && it > price && price > 0 },
            )
        }
    }
}

internal fun catalogMoney(value: Long): String = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply { maximumFractionDigits = 0 }.format(value)

/** Adapter grid dengan cache gambar Coil dan animasi masuk satu kali. */
internal class CatalogAdapter(
    private val base: String,
    private val motionEnabled: () -> Boolean,
    private val detail: (CatalogProduct) -> Unit,
) : ListAdapter<CatalogProduct, CatalogAdapter.Holder>(object : DiffUtil.ItemCallback<CatalogProduct>() {
    override fun areItemsTheSame(oldItem: CatalogProduct, newItem: CatalogProduct) = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: CatalogProduct, newItem: CatalogProduct) = oldItem == newItem
}) {
    private val animated = mutableSetOf<String>()
    var animateInitial = true
    var catalog: List<CatalogProduct> = emptyList()

    class Holder(val binding: ItemCompanionProductBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(
        ItemCompanionProductBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val product = getItem(position)
        val binding = holder.binding
        bindCatalogCard(binding, product, base, catalog)
        binding.root.setOnClickListener { detail(product) }
        binding.root.setOnTouchListener { view, event ->
            if (motionEnabled()) when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    view.animate().cancel()
                    view.alpha = 1f
                    view.translationY = 0f
                    view.animate().scaleX(.96f).scaleY(.96f).setStartDelay(0).setDuration(110).setInterpolator(DecelerateInterpolator()).start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(130).setInterpolator(DecelerateInterpolator()).start()
            }
            false
        }
        holder.itemView.animate().cancel()
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        holder.itemView.scaleX = 1f
        holder.itemView.scaleY = 1f
        if (animateInitial && position < 8 && animated.add(product.id) && motionEnabled()) {
            holder.itemView.alpha = .7f
            holder.itemView.translationY = 6 * holder.itemView.resources.displayMetrics.density
            holder.itemView.animate().alpha(1f).translationY(0f).setStartDelay(position * 35L).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.itemView.animate().cancel()
        holder.binding.productPhoto.dispose()
        super.onViewRecycled(holder)
    }
}

/** Slot teks opsional mengikuti data yang tersedia, dengan tinggi yang sama di dalam grid. */
internal fun bindCatalogCard(binding: ItemCompanionProductBinding, product: CatalogProduct, base: String, group: List<CatalogProduct>) = with(binding) {
    fun TextView.optional(value: String?, reserve: Boolean) {
        text = value.orEmpty()
        visibility = if (value != null) View.VISIBLE else if (reserve) View.INVISIBLE else View.GONE
    }
    productName.text = product.name
    productPrice.text = product.price?.let(::catalogMoney) ?: "Price unavailable"
    productPrice.setTextColor(root.context.getColor(if (product.price != null) R.color.sm_price else R.color.sm_muted))
    productCategory.optional(product.category, group.any { it.category != null })
    productSize.optional(product.size, group.any { it.size != null })
    productStock.optional(product.stock?.let { if (it > 0) "$it in stock" else "Out of stock" }, group.any { it.stock != null })
    productStock.setTextColor(root.context.getColor(if (product.stock == 0) R.color.sm_error else R.color.sm_success))
    productOriginalPrice.optional(product.originalPrice?.let(::catalogMoney), group.any { it.originalPrice != null })
    productOriginalPrice.paintFlags = productOriginalPrice.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
    productDiscount.optional(if (product.originalPrice != null) "Offer" else null, false)
    productPhoto.contentDescription = "Photo of ${product.name}"
    productPhoto.load(product.imagePath?.let { base + it }) {
        crossfade(false)
        placeholder(android.R.drawable.ic_menu_gallery)
        fallback(android.R.drawable.ic_menu_gallery)
        error(android.R.drawable.ic_menu_gallery)
    }
}
