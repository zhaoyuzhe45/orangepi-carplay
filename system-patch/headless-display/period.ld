ENTRY(connector_state)
connector_state = 0x1d1e0;
active_mode = 0x1d530;
v_refresh = 0x1f140;
dpi_constants = 0x6b8a0;
SECTIONS {
  .report 0x494dc : { *(.report) }
  .clock  0x51c30 : { *(.clock) }
}
ASSERT(SIZEOF(.report) == 0x49530 - 0x494dc, "attributes span changed")
ASSERT(SIZEOF(.clock) == 0x51c68 - 0x51c30, "synthetic clock span changed")
