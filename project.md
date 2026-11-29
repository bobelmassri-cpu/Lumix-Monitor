# PROJECT.MD — Lumix Monitor (Monitor+ Edition)

## 1. Project Overview & Core Philosophy
**Lumix Monitor** is an unofficial, ultra-low-latency Android live view monitor app built for the Panasonic Lumix S5 (and compatible Lumix bodies). 
It replaces the official Lumix Sync app (which suffers from non-hideable, distracting UI) with a clean, reverse-engineered implementation of the camera's Wi-Fi API, combined with the professional cinema toolset of **Monitor+**.

### Core Tenets (STRICT RULES FOR AGENTS):
1. **Clean Feed First (Zero Clutter):** The default view must be 100% unobstructed video. All Monitor+ tools, scopes, and camera controls must be toggleable via a minimalist collapsible HUD (single tap to toggle HUD, long-press to lock screen).
2. **Zero-Allocation Hot Loops:** The UDP receiving loop (~30fps) and OpenGL rendering pipeline must never allocate new `byte[]`, `Bitmap`, or heavy objects per frame.
3. **Unbroken Recording Continuity:** Live view must never drop when starting/stopping camera recording (smooth transition between UDP header offset `254` and `238`) and must preserve automatic Wi-Fi reconnection.

---

## 2. Current Technical Architecture & Protocol Specs
* **Platform:** Android 8.0 (API 26) or higher.
* **Target Hardware:** Panasonic Lumix S5 (tested on firmware ver. 2.9)[cite: 1].
* **Connection:** Wi-Fi Direct (`192.168.54.1`)[cite: 1].
* **Control Protocol:** HTTP GET requests to `http://192.168.54.1/cam.cgi`[cite: 1].
  * `accctrl` handshake is NOT supported on Lumix S5 and is skipped by default[cite: 1].
  * Switches camera to rec mode via `cam.cgi?mode=camcmd&value=recmode`[cite: 1].
* **Video Stream Protocol:**
  * Incoming UDP stream on port `49152` (~30fps MJPEG)[cite: 1].
  * **Payload Offsets:**
    * Normal standby offset: `254` bytes[cite: 1].
    * Recording offset: `238` bytes[cite: 1].
    * Bytes `0..238/254` contain binary camera metadata/telemetry.
* **Already Implemented Features:**
  * Live view via UDP stream (~30fps)[cite: 1].
  * False color overlay for exposure monitoring[cite: 1].
  * V-Log normalization for accurate false color in log footage[cite: 1].
  * Continuous live view during recording[cite: 1].
  * Auto-reconnect on Wi-Fi drop[cite: 1].

---

## 3. Agent Implementation Roadmap (Monitor+ Feature Set)

Agents must implement tasks modularly, following the phases below.

### Phase 1: Network, Memory & Multi-Camera Hardening
* **Task 1.1: Zero-GC UDP & Bitmap Pooling**
  * Pre-allocate reusable `byte[]` packet buffers and use `BitmapFactory.Options.inBitmap` (or direct Texture upload) to eliminate Garbage Collection pauses at 30fps.
  * Increase `DatagramSocket.receiveBufferSize` to `512 * 1024`.
* **Task 1.2: Dynamic JPEG SOI Marker Scanner**
  * Fast-check offsets `254` and `238` for JPEG magic bytes (`0xFF`, `0xD8`)[cite: 1].
  * Fallback: Scan bytes `128..512` for `0xFF 0xD8` to automatically support other Lumix cameras (S5II, GH5, GH6, S1H)[cite: 1].
* **Task 1.3: Wi-Fi Network Pinning (`bindProcessToNetwork`)**
  * Bind the app process to `NetworkCapabilities.TRANSPORT_WIFI` via `ConnectivityManager` so Android never routes `192.168.54.1` traffic over mobile data when Wi-Fi lacks internet.
* **Task 1.4: Smart `accctrl` Handshake Fallback**
  * Keep S5 fast-skip as default[cite: 1], or attempt `accctrl` with a fast 1.0s timeout on unknown camera models for broader Lumix compatibility[cite: 1].

### Phase 2: Monitor+ GPU Shader Pipeline (OpenGL ES 3.0)
* **Task 2.1: Multi-Pass OpenGL ES 3.0 Renderer**
  * Move frame rendering to `GLSurfaceView` / `TextureView` with a modular GLSL fragment shader pipeline:
    `Input Texture -> De-Log / 3D LUT Pass -> Assist Pass (Peaking / Zebra / False Color) -> Geometry Transform (Anamorphic / Flip / Zoom)`.
* **Task 2.2: 3D LUT (`.cube`) Engine & Split Wipe**
  * Parse 17x/33x/64x `.cube` files into a `GL_TEXTURE_3D`.
  * Support built-in V-Log to Rec.709 normalization[cite: 1] + user-imported `.cube` files from local storage.
  * Add **LUT Opacity (0–100%)** and an interactive **Split-Screen Wipe** (vertical divider comparing raw V-Log vs. LUT).
  * Add toggle for **Pre-LUT vs. Post-LUT Analysis** (determines whether Scopes/False Color/Zebras evaluate raw V-Log or LUT-graded pixels).
* **Task 2.3: Advanced False Color (Multi-Profile + IRE Legend)**
  * Upgrade existing False Color[cite: 1] to GPU shader with selectable profiles: **Standard, ARRI, Atomos, and Custom IRE**.
  * Render a clean IRE Color Scale Legend bar at the bottom of the screen when False Color is active.
* **Task 2.4: Focus Peaking + Monochrome Assist Mode**
  * Implement a Sobel/Laplacian edge filter in GLSL with adjustable threshold (`1..10`), color (`Red`, `Green`, `Blue`, `Yellow`, `White`), and **Grayscale Background Mode** (desaturates the video image so colored focus edges stand out).
* **Task 2.5: Dual Zebra Stripes**
  * Implement animated diagonal shader stripes with two independent channels:
    * **Zebra 1 (Highlight Clipping):** e.g., `> 95% IRE`.
    * **Zebra 2 (Target Band / Skin Tone):** e.g., `65% - 75% IRE`.
* **Task 2.6: Anamorphic Desqueeze, Flip & Pinch-to-Zoom**
  * Vertex matrix scaling for anamorphic ratios: `1.0x`, `1.25x`, `1.33x`, `1.5x`, `1.6x`, `1.8x`, `2.0x`.
  * Horizontal Mirror, Vertical Flip, and 180° Rotate.
  * Smooth 2-finger Pinch-to-Zoom (up to 4x) and Pan across the live image.

### Phase 3: Real-Time Video Scopes (Waveform, Parade, Vectorscope, Histogram)
* **Task 3.1: Downsampled Compute Pipeline for Scopes**
  * Downsample the current frame (e.g., to `256x144`) via an offscreen FBO or worker thread to calculate scopes at 30fps without dropping video frames.
* **Task 3.2: Luma Waveform & RGB Parade**
  * Render Luma Waveform and side-by-side RGB Parade with graticule lines at `0, 20, 40, 60, 80, 100 IRE`.
* **Task 3.3: Vectorscope with Skin-Tone Line**
  * Plot UV/CbCr coordinates onto a circular vectorscope with R, M, B, Cy, G, Yl targets and the **I-Line (Skin Tone indicator)**, plus 2x/5x zoom.
* **Task 3.4: Floating Draggable Scope Docks**
  * Allow scopes (Histogram, Waveform, Parade, Vectorscope) to be docked in corners or dragged freely, with adjustable size (`Small`, `Medium`, `Large`) and background opacity (`20%–90%`).

### Phase 4: Cinema Framing, Onion Skin & Proxy Recorder
* **Task 4.1: Framing Guides, Grids & Curtain Masking**
  * Aspect ratios: `2.39:1`, `2.35:1`, `1.85:1`, `16:9`, `9:16` (Vertical), `4:3`, `1:1`.
  * Adjustable black-bar masking opacity outside the active aspect ratio (`0%`, `50%`, `75%`, `100%`).
  * Overlays: Rule of Thirds, Golden Ratio, Crosshair, and Action/Title Safe Areas (`80%`, `90%`).
* **Task 4.2: Onion Skin (Ghost Frame Overlay)**
  * Capture current live frame (or load a reference PNG/JPG) and blend it over the live feed with an opacity slider (`0–100%`).
* **Task 4.3: On-Device Proxy Recording & Instant Playback**
  * Encode the OpenGL surface (optionally with LUT baked in) to an H.264 `.mp4` file via Android `MediaCodec` + `MediaMuxer` for instant review on set.

### Phase 5: Camera Telemetry & Touch Control (`cam.cgi` & UDP Header)
* **Task 5.1: UDP Header Telemetry Parser & Tally Light**
  * Automatically trigger a **Red Tally Light Border** when UDP payload offset switches from `254` to `238` (recording active)[cite: 1].
  * Parse bytes `0..238` of the UDP packet to extract real-time camera status (F-stop, Shutter, ISO, Battery) without HTTP polling overhead.
* **Task 5.2: Touch Autofocus & Focus Pulling (`cam.cgi`)**
  * Map screen tap coordinates `(x, y)` normalized `(0.0..1.0)` to `cam.cgi?mode=camctrl&type=touchaf&value=X/Y`.
  * Add optional manual focus rack controls (`tele-fast`, `tele-normal`, `wide-normal`, `wide-fast`).
* **Task 5.3: Collapsible Monitor+ Style Control Bar & Touch Lock**
  * Single tap shows/hides the Monitor+ bottom tool dock and top camera telemetry bar.
  * Dedicated **Touch Lock icon** (requires long-press to unlock) to prevent accidental taps while rigging, plus optional automatic 100% screen brightness on connect.

---

## 4. Coding Guidelines & Guardrails for Agents
* **Architecture:** Clean MVVM / MVI using Kotlin Coroutines and `StateFlow` for UI state. Keep `DatagramSocket` reading strictly on `Dispatchers.IO` and OpenGL rendering on the dedicated GLThread.
* **Resilience:** Never crash on corrupt UDP datagrams, partial JPEG frames, or `cam.cgi` HTTP timeouts[cite: 1]. Silently drop invalid frames and rely on the existing auto-reconnect state machine[cite: 1].
* **Minimal Dependencies:** Use native Android APIs (`OpenGL ES 3.0`, `MediaCodec`, `DatagramSocket`, `ConnectivityManager`). Avoid bloated image or networking libraries in the streaming path.