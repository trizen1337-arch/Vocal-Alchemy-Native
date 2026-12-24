// SPDX-License-Identifier: GPL-3.0-or-later
#include "BeatKeyAnalysis.h"
#include <iostream>
int main(int argc,char** argv) {
    if(argc!=2) {std::cerr<<"usage: va-beat-key path.wav\n";return 2;}
    auto result=va::analysis::analyzeWav(argv[1]);
    std::cout<<va::analysis::json(result)<<'\n';
    return result.error.empty()&&!result.canceled?0:1;
}
