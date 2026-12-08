// Rockchip HWC1, arm64. Only two existing instruction spans are replaced.
// Offsets and layout are pinned by the build script's firmware hash.
.section .report,"ax",@progbits
    mov x0, x22                         // DrmConnector *
    bl connector_state
    cmp w0, #1                          // DRM_MODE_CONNECTED
    ldr w13, [x23, #0x8c]               // existing external display rate
    b.eq 1f
    mov w13, #30
1:  ldp w21, w0, [x22, #0x2c]           // mm_width()/mm_height() on this ROM
    ldp w8, w9, [x23, #0x78]            // framebuffer dimensions, unchanged
    mov w10, #25400
    mul w11, w8, w10
    cmp w8, w9
    mul w10, w9, w10
    csel w12, w8, w9, lo
    cmp w12, #0x437
    udiv w11, w11, w21
    cset w12, hi
    udiv w10, w10, w0
    ucvtf s0, w11
    mov w11, #0xca00
    ucvtf s1, w10
    adr x10, dpi_constants
    // Fall through to vendor DPI and 1e9 / w13 period calculations.

.section .clock,"ax",@progbits
    cbz x21, 2f
    mov x0, x21
    bl connector_state
    cmp w0, #1
    b.ne 2f
    mov x0, x21
    bl active_mode
    bl v_refresh
    fcmp s0, #0.0
    b.le 3f                             // keep stock fallback for invalid external timing
    fmov s8, s0
    b 3f
2:  fmov s8, #30.0
    nop
3:  // Fall through to vendor timer using the selected rate.
