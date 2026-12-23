package de.felixdieterle.babaphone.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import de.felixdieterle.babaphone.R
import de.felixdieterle.babaphone.network.DeviceInfo

class DeviceAdapter(
    private val devices: MutableList<DeviceInfo>,
    private val onDeviceClick: (DeviceInfo) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    private var selectedKey: String? = null

    class DeviceViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val card: MaterialCardView = view as MaterialCardView
        val deviceName: TextView = view.findViewById(R.id.deviceName)
        val deviceAddress: TextView = view.findViewById(R.id.deviceAddress)
        val selectedBadge: TextView = view.findViewById(R.id.deviceSelectedBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_device, parent, false)
        return DeviceViewHolder(view)
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        val device = devices[position]
        holder.deviceName.text = device.name
        holder.deviceAddress.text = "${device.address}:${device.port}"

        val selected = keyOf(device) == selectedKey
        val density = holder.itemView.resources.displayMetrics.density
        holder.card.strokeWidth = if (selected) (2 * density).toInt() else 0
        holder.card.strokeColor = MaterialColors.getColor(
            holder.card,
            com.google.android.material.R.attr.colorPrimary
        )
        holder.selectedBadge.visibility = if (selected) View.VISIBLE else View.GONE
        holder.card.isClickable = true
        holder.card.setOnClickListener {
            onDeviceClick(device)
        }
    }

    override fun getItemCount() = devices.size

    fun addDevice(device: DeviceInfo) {
        if (devices.none { keyOf(it) == keyOf(device) }) {
            devices.add(device)
            notifyItemInserted(devices.size - 1)
        }
    }

    fun removeDevice(device: DeviceInfo) {
        val index = devices.indexOfFirst { keyOf(it) == keyOf(device) }
        if (index != -1) {
            devices.removeAt(index)
            notifyItemRemoved(index)
        }
    }

    fun setSelected(device: DeviceInfo?) {
        selectedKey = device?.let { keyOf(it) }
        notifyDataSetChanged()
    }

    fun clear() {
        devices.clear()
        notifyDataSetChanged()
    }

    private fun keyOf(device: DeviceInfo): String = "${device.name}|${device.address}:${device.port}"
}
