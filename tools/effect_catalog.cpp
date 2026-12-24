// Prints the effects as the app gets them, for the tests' stand-in engine:
// app/src/test/resources/effects.json. host_checks.sh compares the two.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include <cstdio>
#include "EffectHost.h"

int main() {
    EffectHost::instance().scan("");
    std::string s = EffectHost::instance().catalogJson();
    // One effect a line, so that a change can be read.
    for (size_t at = 0; (at = s.find("},{\"id\"", at)) != std::string::npos; at += 3) s.insert(at + 2, "\n");
    printf("%s\n", s.c_str());
}
