package com.smartmarket.kiosk.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.smartmarket.kiosk.data.model_data.Product
import com.smartmarket.kiosk.databinding.ItemProductBinding
import com.smartmarket.kiosk.utilitas.formatRupiah

/** One in-card menu at a time. Selection follows identity, never a recycled position. */
class PengaturDaftarProduk(
    private val onClick: (Product) -> Unit,
    private val onNavigate: (Product) -> Unit,
    private val tampilkanStok: Boolean = true,
) : ListAdapter<Product, PengaturDaftarProduk.Holder>(Diff) {
    private var selectedId: String? = null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemProductBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val manager = (parent as? RecyclerView)?.layoutManager as? LinearLayoutManager
        if (manager?.orientation == RecyclerView.HORIZONTAL) {
            binding.root.layoutParams.width = (216 * parent.resources.displayMetrics.density).toInt()
        }
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == ACTIONS }) {
            holder.showActions(getItem(position).id == selectedId)
        } else holder.bind(getItem(position))
    }

    override fun onCurrentListChanged(previousList: MutableList<Product>, currentList: MutableList<Product>) {
        if (currentList.none { it.id == selectedId }) selectedId = null
    }

    private fun select(id: String?) {
        val old = selectedId
        selectedId = id
        currentList.indexOfFirst { it.id == old }.takeIf { it >= 0 }?.let { notifyItemChanged(it, ACTIONS) }
        currentList.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { notifyItemChanged(it, ACTIONS) }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.recycle()
        super.onViewRecycled(holder)
    }

    inner class Holder(private val binding: ItemProductBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            val toggle = View.OnClickListener {
                currentProduct()?.let { select(if (selectedId == it.id) null else it.id) }
            }
            binding.root.setOnClickListener(toggle)
            binding.btnProductActions.setOnClickListener(toggle)
            binding.actionsPanel.setOnClickListener { select(null) }
            binding.btnDetailProduct.setOnClickListener {
                currentProduct()?.let { select(null); onClick(it) }
            }
            binding.btnNavigateProduct.setOnClickListener {
                currentProduct()?.let { select(null); onNavigate(it) }
            }
        }

        private fun currentProduct(): Product? = bindingAdapterPosition
            .takeIf { it != RecyclerView.NO_POSITION }?.let { getItem(it) }

        fun bind(product: Product) {
            FotoProduk.tampilkan(binding.imgProduct, product)
            binding.tvName.text = product.name
            binding.tvPrice.text = formatRupiah(product.price)
            binding.tvStock.text = "Stock information unavailable"
            binding.tvStock.visibility = if (tampilkanStok) View.VISIBLE else View.GONE
            binding.btnProductActions.contentDescription = "Show actions for ${product.name}"
            binding.btnDetailProduct.contentDescription = "View details for ${product.name}"
            binding.btnNavigateProduct.contentDescription = "Navigate to ${product.name}"
            showActions(product.id == selectedId)
        }

        fun showActions(show: Boolean) {
            binding.actionsPanel.visibility = if (show) View.VISIBLE else View.GONE
            binding.btnProductActions.importantForAccessibility = if (show)
                View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }

        fun recycle() {
            FotoProduk.clear(binding.imgProduct)
            showActions(false)
        }
    }

    private companion object {
        const val ACTIONS = "actions"
        val Diff = object : DiffUtil.ItemCallback<Product>() {
            override fun areItemsTheSame(a: Product, b: Product) = a.id == b.id
            override fun areContentsTheSame(a: Product, b: Product) = a == b
        }
    }
}
