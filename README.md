# Lumix Monitor (Monitor+ Cinema Edition)

An ultra-low-latency, professional cinema live view monitor app for the **Panasonic Lumix S5** and compatible Lumix bodies (S5II, GH5, GH6, S1H).

Built from scratch by reverse engineering the Panasonic Wi-Fi API, it replaces the official Lumix Sync app with a clean, 100% unobstructed video feed combined with the professional toolset of high-end field monitors (SmallHD PageOS / Monitor+).

---

## ✨ Features

### 🎨 GPU Rendering & Color Science (OpenGL ES 3.0)
- **Zero-Allocation GPU Pipeline:** Hardware-accelerated OpenGL ES 3.0 GLSL shader pipeline running on a dedicated thread.
- **3D LUT (`.cube`) Engine:**
  - Fast parser supporting 17x, 33x, and 64x `.cube` files uploaded to a 3D texture with trilinear interpolation.
  - Built-in mathematical Panasonic V-Log $\to$ Rec.709 normalization.
  - Storage file picker to import custom `.cube` LUTs on set.
  - Interactive **Split-Screen Wipe** divider with live position tracking.
  - **Pre-LUT vs. Post-LUT Analysis** toggle to evaluate raw log data vs graded output.
- **EL Zone System (Ed Lachman, ASC):**
  - ASC stop-based exposure tool mapping V-Log linear values into exact exposure stops ($-6\text{ EV}$ to $+6\text{ EV}$) relative to $18\%$ middle gray.
- **Advanced False Color:** Selectable profiles (Standard Cinema IRE, ARRI False Color, Atomos, Custom, and EL Zone) with a dynamic scale legend bar.
- **Focus Peaking & Monochrome Assist:** 3x3 Sobel edge filter in GLSL with adjustable sensitivity, 5 colors (Red, Green, Blue, Yellow, White), and Black & White background mode.
- **Dual Animated Zebras:** Independent highlight clipping ($> 95\%$ IRE) and skin tone target band ($65\%-75\%$ IRE) diagonal animated stripes.
- **Anamorphic Desqueeze & Geometry:** Matrix scaling for `1.0x`, `1.25x`, `1.33x`, `1.5x`, `1.8x`, `2.0x`, H/V mirror, $180^\circ$ rotation, and 2-finger pinch-to-zoom (up to $4\times$) and pan.

### 📊 Real-Time Video Scopes
- **Zero-Drop Compute Worker:** Offscreen $256 \times 144$ subsampling pipeline running on background coroutines with zero heap allocations.
- **Luma Waveform:** 256-column luminance distribution with graticule lines at $0, 20, 40, 60, 80, 100$ IRE.
- **RGB Parade:** Side-by-side Red, Green, and Blue channels.
- **Vectorscope & Skin Tone Line:** Circular chroma vectorscope with calibrated $75\%$ saturation targets, amber **I-Line ($123^\circ$) skin-tone indicator**, and $1\times / 2\times / 5\times$ zoom.
- **RGB + Luma Histogram:** 256-bin real-time graph.
- **Floating Draggable Dock:** 1-finger touch drag, corner auto-snapping, 4-corner docking, dynamic sizes (`S`, `M`, `L`), and adjustable opacity ($35\%-90\%$).

### 📐 Cinema Framing, Onion Skin & Media
- **Aspect Ratio Guides:** `2.39:1`, `2.35:1`, `1.85:1`, `16:9`, `9:16` (Vertical), `4:3`, `1:1`.
- **Curtain Masking:** Adjustable black-bar opacity ($0\%$, $50\%$, $75\%$, $100\%$).
- **Composition Grids:** Rule of Thirds, Golden Ratio ($\phi = 1.618$), Center Crosshair, and Action/Title Safe Areas ($90\% / 80\%$).
- **Onion Skin:** Real-time GPU ghost frame blending on `GL_TEXTURE2` with adjustable opacity, live frame capture, and external reference image picker.
- **On-Device H.264 Proxy Recorder:** Hardware encoding of the OpenGL surface (with 3D LUT baked in) to `.mp4` using Android `MediaCodec` + `MediaMuxer` on an encoder `EGLSurface`.
- **Still Frame Export:** Exports high-res JPEGs with embedded camera EXIF metadata (F-stop, Shutter, ISO, Date, Camera Model) directly to device Gallery.
- **Director's Stream Server:** Built-in HTTP MJPEG streaming server on port `8080` for local client/director monitoring on iPads and laptops.

### 📡 Camera Control & Telemetry
- **Zero-Latency Red Tally Border:** Hardware-level red border triggered automatically when UDP header payload offset switches to $238$ upon camera recording start.
- **UDP Header Telemetry Parser:** Decodes real-time F-stop, Shutter Speed, ISO, and Battery percentage from packet headers without HTTP polling overhead.
- **Touch Autofocus:** Normalized tap coordinates mapped to `cam.cgi?mode=camctrl&type=touchaf&value=X/Y` with animated reticle.
- **Manual Focus Rack Pulling:** One-tap rack focus controls (`wide-fast`, `wide-normal`, `tele-normal`, `tele-fast`).
- **Stereo Audio VU Meters:** Compact dual-channel audio meter with peak decay embedded in the top telemetry bar.
- **Bluetooth LE Auto-Wake:** Scans for Lumix BLE service to wake camera Wi-Fi without opening camera physical menus.
- **Permanent Screen Keep-Awake:** Window flags prevent the phone display from dimming or locking during shooting.

---

## 🛠️ Architecture & Protocol

- **Wi-Fi Binding:** Process pinned via `ConnectivityManager.bindProcessToNetwork` so camera traffic (`192.168.54.1`) is never routed via mobile data.
- **Dynamic JPEG SOI Scanner:** Fast-checks standard Lumix offsets ($254$ standby, $238$ recording) in $O(1)$, falling back to scanning range $128..512$ for other camera bodies.
- **Zero-GC Hot Path:** Pre-allocated byte buffers, packet buffers, and double-buffered `inBitmap` recycling to eliminate GC pauses at 30fps.
- **Minimal Dependencies:** Built strictly on native Android APIs (`OpenGL ES 3.0`, `MediaCodec`, `DatagramSocket`, `ConnectivityManager`).

---

## 📱 Requirements
- Android 8.0 (API 26) or higher.
- Panasonic Lumix S5 (or compatible Lumix camera).
- Wi-Fi Direct connection to the camera hotspot.

---

## 🚀 Usage

1. On the camera, enable Wi-Fi (**Menu** $\to$ **Setup** $\to$ **Wi-Fi** $\to$ **Wi-Fi Function** $\to$ **New Connection** $\to$ **Remote Shooting & View**).
2. Connect your Android phone to the camera's Wi-Fi network.
3. Open **Lumix Monitor** — live view connects automatically with maximum brightness and wake-lock enabled.
4. **Touch controls:**
   - **Single tap:** Toggles the HUD and telemetry bar on/off for a 100% clean video feed.
   - **2-finger pinch:** Zoom in up to $4\times$ and pan around. Double-tap resets.
   - **Long-press:** Locks/unlocks touch controls to prevent accidental taps while rigging.

---

## 📄 License
MIT License
