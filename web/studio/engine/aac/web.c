// AAC for browsers that have no encoder of their own (iPhones before iOS 26):
// VisualOn's, as Android itself used to have, one frame of stereo at a time.
#include <emscripten.h>
#include <string.h>
#include "voAAC.h"
#include "cmnMemory.h"

static VO_AUDIO_CODECAPI api;
static VO_MEM_OPERATOR memory;
static VO_CODEC_INIT_USERDATA user;
static VO_HANDLE it;
static short pcm[2048];
static unsigned char out[8192];

EMSCRIPTEN_KEEPALIVE short* aac_in(void) { return pcm; }
EMSCRIPTEN_KEEPALIVE unsigned char* aac_out(void) { return out; }
EMSCRIPTEN_KEEPALIVE int aac_open(int rate, int bitrate) {
    voGetAACEncAPI(&api);
    memory.Alloc = cmnMemAlloc; memory.Copy = cmnMemCopy; memory.Free = cmnMemFree; memory.Set = cmnMemSet; memory.Check = cmnMemCheck;
    user.memflag = VO_IMF_USERMEMOPERATOR; user.memData = &memory;
    if (api.Init(&it, VO_AUDIO_CodingAAC, &user) != VO_ERR_NONE) return 0;
    AACENC_PARAM p; memset(&p, 0, sizeof p);
    p.sampleRate = rate; p.bitRate = bitrate; p.nChannels = 2; p.adtsUsed = 0;
    return api.SetParam(it, VO_PID_AAC_ENCPARAM, &p) == VO_ERR_NONE;
}
/** The 1024 frames in aac_in(); how many bytes are in aac_out(). */
EMSCRIPTEN_KEEPALIVE int aac_frame(void) {
    VO_CODECBUFFER in = {0}, to = {0}; VO_AUDIO_OUTPUTINFO info;
    in.Buffer = (unsigned char*)pcm; in.Length = sizeof pcm;
    api.SetInputData(it, &in);
    to.Buffer = out; to.Length = sizeof out;
    return api.GetOutputData(it, &to, &info) == VO_ERR_NONE ? (int)to.Length : -1;
}
EMSCRIPTEN_KEEPALIVE void aac_close(void) { api.Uninit(it); }
