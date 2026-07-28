package com.drtawfik.securebtchat;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("MissingPermission")
public class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.Holder> {

    public interface OnDeviceClick {
        void onClick(BluetoothDevice device);
    }

    private final List<BluetoothDevice> devices = new ArrayList<>();
    private final OnDeviceClick onClick;

    public DeviceAdapter(OnDeviceClick onClick) {
        this.onClick = onClick;
    }

    public void addDevice(BluetoothDevice device) {
        for (BluetoothDevice d : devices) {
            if (d.getAddress().equals(device.getAddress())) return;
        }
        devices.add(device);
        notifyItemInserted(devices.size() - 1);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void clear() {
        devices.clear();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_device, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        BluetoothDevice d = devices.get(position);
        String name;
        try {
            name = d.getName();
        } catch (SecurityException e) {
            name = null;
        }
        h.name.setText(name != null ? name : h.itemView.getContext().getString(R.string.unknown_device));
        h.address.setText(d.getAddress());
        h.itemView.setOnClickListener(v -> onClick.onClick(d));
    }

    @Override
    public int getItemCount() {
        return devices.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView address;

        Holder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.txtName);
            address = itemView.findViewById(R.id.txtAddress);
        }
    }
}
