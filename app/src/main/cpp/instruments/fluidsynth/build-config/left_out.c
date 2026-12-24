/* Stands in for the parts of FluidSynth that are not built: its settings ask
 * each of them for theirs. Vocal Alchemy, GPL-3.0-or-later. */
#include "fluidsynth_priv.h"
#include "fluid_settings.h"
#include "fluid_cmd.h"
#include "fluid_adriver.h"
#include "fluid_mdriver.h"

void fluid_shell_settings(fluid_settings_t *settings) { (void)settings; }
void fluid_audio_driver_settings(fluid_settings_t *settings) { (void)settings; }
void fluid_midi_driver_settings(fluid_settings_t *settings) { (void)settings; }
void fluid_file_renderer_settings(fluid_settings_t *settings) { (void)settings; }
