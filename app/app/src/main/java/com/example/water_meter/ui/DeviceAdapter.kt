package com.example.water_meter.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.water_meter.R
import com.example.water_meter.ble.DeviceItem

class DeviceAdapter(private val onClick: (DeviceItem) -> Unit) :
    RecyclerView.Adapter<DeviceAdapter.ViewHolder>() {

    private val items = mutableListOf<DeviceItem>()

    fun submit(list: List<DeviceItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_device, parent, false)
        return ViewHolder(v)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.name.text = item.name.ifEmpty { "（未命名）" }
        holder.info.text = "编号 ${item.deviceNumber ?: "?"}   RSSI ${item.rssi}   ${item.address}"
        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    class ViewHolder(v: View) : RecyclerView.ViewHolder(v) {
        val name: TextView = v.findViewById(R.id.deviceName)
        val info: TextView = v.findViewById(R.id.deviceInfo)
    }
}
