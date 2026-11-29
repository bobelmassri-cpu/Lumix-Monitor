# Changelog

All notable changes to the **Lumix Monitor** project are documented in this file.

---

## [2.0.0] - Monitor+ Professional Cinema Edition

### 🚀 Major Highlights
Transformed the lightweight monitor into a professional cinema monitoring ecosystem featuring an **OpenGL ES 3.0 GPU shader pipeline**, **3D LUT engine**, **real-time video scopes**, **hardware H.264 proxy recorder**, **zero-latency tally light**, and **EL Zone exposure evaluation**.

---

### 🎨 GPU Rendering & Color Pipeline (OpenGL ES 3.0)
- **Modular Fragment Shader Pipeline:** Replaced CPU bitmap drawing with a multi-pass GLSL hardware pipeline running on a dedicated `GLThread`.
- **3D LUT (`.cube`) Engine:**
  - Fast parser supporting 17x, 33x, and 64x 3D LUT files uploaded directly to `GL_TEXTURE_3D` with hardware trilinear interpolation.
  - Built-in mathematical Panasonic V-Log $\to$ Rec.709 transfer curve.
  - Storage file picker to import custom `.cube` LUTs on set.
  - Interactive **Split-Screen Wipe** divider with live position tracking.
  - **Pre-LUT vs. Post-LUT Analysis** toggle to evaluate raw log data vs graded output.
- **EL Zone System (Ed Lachman, ASC):**
  - Integrated ASC stop-based exposure tool mapping V-Log linear values into exact exposure stops ($-6\text{ EV}$ to $+6\text{ EV}$) relative to $18\%$ middle gray.
- **Advanced False Color:**
  - Added selectable profiles: Standard Cinema IRE, ARRI False Color, Atomos, Custom, and EL Zone.
  - Dynamic IRE/Stop color scale legend bar displayed when false color is enabled.
- **Focus Peaking & Monochrome Assist:**
  - 3x3 Sobel edge-detection filter in GLSL with adjustable sensitivity.
  - 5 selectable colors: Red, Green, Blue, Yellow, White.
  - Grayscale background mode (desaturates video so colored focus edges stand out).
- **Dual Animated Zebras:**
  - Two independent channels: Highlight clipping ($> 95\%$ IRE) and skin tone target band ($65\%-75\%$ IRE).
  - Time-animated diagonal stripes on GPU.
- **Geometry & Anamorphic Desqueeze:**
  - Hardware vertex matrix scaling: `1.0x`, `1.25x`, `1.33x`, `1.5x`, `1.8x`, `2.0x`.
  - Horizontal Mirror, Vertical Flip, and $180^\circ$ rotation.
  - Smooth 2-finger pinch-to-zoom (up to $4\times$) and pan with double-tap reset.

---

### 📊 Real-Time Cinema Scopes
- **Downsampled Compute Worker:** Offscreen $256 \times 144$ zero-allocation worker running on background coroutines (`Dispatchers.Default`) with atomic locks to ensure 0 video frame drops.
- **Luma Waveform:** 256-column luminance distribution with graticules at $0, 20, 40, 60, 80, 100$ IRE.
- **RGB Parade:** Side-by-side Red, Green, and Blue parade with graticule lines.
- **Vectorscope & Skin Tone Line:**
  - Circular chroma vectorscope plotting Rec.709 $U/V$ coordinates.
  - Calibrated $75\%$ saturation targets (Red, Magenta, Blue, Cyan, Green, Yellow).
  - Amber **I-Line ($123^\circ$) skin-tone indicator**.
  - Interactive $1\times / 2\times / 5\times$ zoom on tap.
- **RGB + Luma Histogram:** 256-bin real-time exposure graph.
- **Floating Draggable Dock:** 1-finger touch drag, corner auto-snapping, 4-corner docking, dynamic sizes (`S`, `M`, `L`), and adjustable background opacity ($35\%-90\%$).

---

### 📐 Cinema Framing, Onion Skin & Media
- **Aspect Ratio Guides:** `2.39:1`, `2.35:1`, `1.85:1`, `16:9`, `9:16` (Vertical), `4:3`, `1:1`.
- **Curtain Masking:** Adjustable black-bar opacity ($0\%$, $50\%$, $75\%$, $100\%$).
- **Composition Grids:** Rule of Thirds, Golden Ratio ($\phi = 1.618$), Center Crosshair, and Action/Title Safe Areas ($90\% / 80\%$).
- **Onion Skin (Ghost Frame Overlay):** Real-time GPU ghost frame blending on `GL_TEXTURE2` with adjustable opacity and live frame capture.
- **On-Device H.264 Proxy Recorder:** Encodes the rendered OpenGL surface (with active 3D LUT baked in) directly to high-quality `.mp4` using Android `MediaCodec` + `MediaMuxer` on an encoder `EGLSurface`.
- **Still Frame Export:** Exports high-res JPEGs with embedded camera EXIF metadata (F-stop, Shutter, ISO, Date, Camera Model) directly to device Gallery.
- **Director's Stream Server:** Built-in HTTP MJPEG streaming server on port `8080` for local client/director monitoring on iPads and laptops.

---

### 📡 Camera Control & Telemetry
- **Zero-Latency Red Tally Border:** Hardware-level red border triggered automatically when the UDP header payload offset switches to $238$ upon camera recording start.
- **UDP Header Telemetry Parser:** Decodes real-time F-stop, Shutter Speed, ISO, and Battery percentage from packet headers (bytes $0..238$) without HTTP polling overhead.
- **Touch Autofocus:** Normalized tap coordinates mapped to `cam.cgi?mode=camctrl&type=touchaf&value=X/Y` with animated corner-bracket reticle.
- **Manual Focus Rack Pulling:** One-tap rack focus controls (`wide-fast`, `wide-normal`, `tele-normal`, `tele-fast`).
- **Stereo Audio VU Meters:** Compact dual-channel audio meter with peak decay embedded in the top telemetry bar.
- **Bluetooth LE Auto-Wake:** Background scanning for Lumix BLE service to wake camera Wi-Fi without opening camera physical menus.

---

### 🛡️ Core Hardening & Reliability
- **Zero-GC Hot Path:** Pre-allocated byte buffers, packet buffers, and double-buffered `inBitmap` recycling to eliminate GC frame pauses.
- **Dynamic JPEG SOI Scanner:** Instant O(1) detection of standby ($254$) vs recording ($238$) offsets, with fallback scanning in range $128..512$ for broader Lumix camera compatibility (S5II, GH5, GH6, S1H).
- **Wi-Fi Network Pinning:** Explicitly pins the process to `NetworkCapabilities.TRANSPORT_WIFI` via `ConnectivityManager.bindProcessToNetwork` so camera traffic bypasses mobile data.
- **Screen Wake-Lock:** Enforced `FLAG_KEEP_SCREEN_ON` and `keepScreenOn="true"` to prevent phone screen timeout during shoots.
- **Automatic 100% Brightness:** Overrides display brightness to maximum on camera connection for sunlight legibility.
- **Categorized UI Drawer:** Redesigned collapsible HUD organized into 4 clean contextual tabs (`EXPOSURE`, `FOCUS`, `FRAMING`, `OUTPUT`) with touch lock protection.
