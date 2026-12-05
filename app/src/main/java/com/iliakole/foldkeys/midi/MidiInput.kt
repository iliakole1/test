package com.iliakole.foldkeys.midi

import android.content.Context
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.HandlerThread

/**
 * Plays the engine from any USB or Bluetooth-paired MIDI keyboard. Opens every
 * device that has an output port, now and as they are plugged in.
 *
 * Handles note on/off (all channels), mod wheel (CC1 → expression, like the
 * vertical slide on the touch keys) and pitch bend (±2 semitones). Callbacks
 * run on a dedicated MIDI thread.
 */
class MidiInput(
    private val context: Context,
    private val onNoteOn: (Int, Int) -> Unit,
    private val onNoteOff: (Int) -> Unit,
    private val onExpression: (Float) -> Unit,
    private val onBend: (Float) -> Unit,
) {
    private val manager: MidiManager? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_MIDI))
            context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
        else null
    private val thread = HandlerThread("midi-in").apply { start() }
    private val handler = Handler(thread.looper)
    private val open = mutableMapOf<Int, Pair<MidiDevice, List<MidiOutputPort>>>()

    private val receiver = object : MidiReceiver() {
        private var status = 0  // running status
        private val data = IntArray(2)
        private var count = 0

        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            for (i in offset until offset + count) byte(msg[i].toInt() and 0xFF)
        }

        private fun byte(b: Int) {
            if (b >= 0xF8) return  // realtime (clock etc.) can appear anywhere
            if (b and 0x80 != 0) {
                status = if (b >= 0xF0) 0 else b
                count = 0
                return
            }
            if (status == 0) return
            data[count++] = b
            val type = status and 0xF0
            val needed = if (type == 0xC0 || type == 0xD0) 1 else 2
            if (count < needed) return
            count = 0
            when (type) {
                0x90 -> if (data[1] == 0) onNoteOff(data[0]) else onNoteOn(data[0], data[1])
                0x80 -> onNoteOff(data[0])
                0xB0 -> if (data[0] == 1) onExpression(data[1] / 63.5f - 1f)
                0xE0 -> onBend(((data[1] shl 7 or data[0]) - 8192) / 4096f)
            }
        }
    }

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) = openDevice(device)
        override fun onDeviceRemoved(device: MidiDeviceInfo) = closeDevice(device.id)
    }

    @Suppress("DEPRECATION")  // the Executor-based variants need API 33
    fun open() {
        val m = manager ?: return
        m.devices.forEach(::openDevice)
        m.registerDeviceCallback(callback, handler)
    }

    private fun openDevice(info: MidiDeviceInfo) {
        if (info.outputPortCount == 0 || open.containsKey(info.id)) return
        manager?.openDevice(info, { device ->
            if (device == null) return@openDevice
            val ports = (0 until info.outputPortCount).mapNotNull { i ->
                device.openOutputPort(i)?.also { it.connect(receiver) }
            }
            open[info.id] = device to ports
        }, handler)
    }

    private fun closeDevice(id: Int) {
        open.remove(id)?.let { (device, ports) ->
            ports.forEach { it.close() }
            device.close()
        }
    }

    @Suppress("DEPRECATION")
    fun close() {
        manager?.unregisterDeviceCallback(callback)
        open.keys.toList().forEach(::closeDevice)
        thread.quitSafely()
    }
}
