// RK3399 Oreo: restore the missing Sink branch in bta_av_rc_disc_done.
// x19 = bta_av_cb. w20 = peer features. Original source path is retained.
.text
.global sink_sdp
sink_sdp:
    // This firmware also compiles out the sink SDP record handle; use the
    // existing runtime profile predicate instead of that permanently zero field.
    bl is_sink_enabled
    cbz w0, source
    mov w0, #0x110c      // AVRCP target: the phone's player
    bl read_peer_features
    mov w20, w0
    mov w0, #0x110e      // Controller: optional absolute volume capability
    bl read_peer_features
    tst w0, #0x200
    orr w8, w20, #0x200
    orr w8, w8, #2
    csel w20, w8, w20, ne
    b features_ready
source:
    ldr w8, [x19, #0x60] // original source guard and implementation
    b source_guard
