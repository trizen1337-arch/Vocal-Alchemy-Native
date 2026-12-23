/* GPL-3.0-or-later integration of GPL-2.0-or-later TAP DSP.
 * Compile separately as C; namespace plugin-library entry points because both
 * modules live in one process/engine rather than separate dynamic libraries. */
#define ladspa_descriptor va_tap_deesser_descriptor
#define tap_init va_tap_deesser_init
#define tap_fini va_tap_deesser_fini
#define mono_descriptor va_tap_deesser_mono_descriptor
#define log10_table va_tap_deesser_log10_table
#define fast_lin2db va_tap_deesser_fast_lin2db
#include "upstream/tap_deesser.c"
