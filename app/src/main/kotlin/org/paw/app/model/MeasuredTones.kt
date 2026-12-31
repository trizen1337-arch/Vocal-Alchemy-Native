package org.paw.app.model

/** Made by tools/beat_maker (tones), from the app's own engine: loudness, then fifteen bands, at three heights. Not by hand. */
internal const val MEASURED_TONES = """
Piano=9ROI/002<9?DJSox9_]ZVN.G.48>CL\w:qtlec\S/I03=HTu
Soft keys=8OLF2,07IYCmxxxx:fda\U/E,?MgAsxs9xwsnh`U-J0F[lCu
808=5]ZQ*346BFN]]`]d5wnpc_+457CHMY^`4xvsqojc+89;HMS`
808 hard=7][P+4357?AGMV]b6vref_,4467@AGMY5xxxvxmd,86::CFM
Sub bass=5[VL):>Kclwxxxxx4hb\UN*L:Koxxxxx4vuttmeW+T:Lxxxx
Pluck=8SND.102;:>CGOYn9[YUQJ/@.47=CISr8fdb_[VN/E07;FPd
Nylon guitar=9RME,02;8>AEMUar9]ZWSL-C/=<@HP\n9hfc`\WO-G0@CJZp
Bells=9YVO:M22.5<Usxxx8xtqof2W0166Gcxo8xxxumdX0V32<;Vd
Music box=9MJC)CI6SBbjqwxx9faZSJ*EN8VDgpvx9db`]ZUM+JZ8`Euq
Strings=7heX.0157:=AGNYl6tvspa+]2;:>EKVh6xxxxxxt,i3:>FPc
Choir pad=7vtg9>?;./6ECEN`7xxxxv<g.05FCFK_7xxxxxxs,h1HAFK^
Brass=7a^O*579;>@DIP\r:rqmdW,N298<BJVn8xxxxxuj,^3:>GUv
Organ=;K52-/48=Vpxxxxx9ZWRA1.7/9AAxxxx:qmhb[M2/80:BBxo
Lead=8XTL..47:;=AEKVj9hb[TK,F0?7;AFRg8xxxxokV,M2@;CPx
Flute=:]XK*5:EIxxxxxxx9qplg\+M5FHxxxxx:xxxxxsh+N6FIxxx
Dusty piano=9QNH.002<9@GRbxx9`^[VN.F.59BK\sx;ntjca[Q.G05CYix
Electric keys=9HGA);<EFYbabafi9LNONH*E:GG\dijl:LNORSXM+J:EG]fh
Clav==WQH131127==@I[s=`]ZUN2C1426?@Sj<lifb_XQ4G253:Xd
Harpsichord=8WRI01116=;?DJPZ8_]ZUN0D/44>=BHR9hfda^YQ1G056AAL
Church organ=6^86./537CBxxxxx5rtkJ5.<04=9Cxsx4xxxxtX60=15?:D[
Marimba=8HE>*?I8KCX\_aae9`ZTNE+@I9OEW\]`:\Z[cTOH+ES9\Fab
Vibes=9MJC)DL8SI_gnuxx9fb[TK*GP9ZLnsxx:eca^ZVM+K\9hLuo
Kalimba=8KG@)>CH;H[Y[]`h9b\WQG+B@U=JZ]ac:ddb\SLF+F?Y=J`a
Glockenspiel=9NJC)B8L=Ggmrxxx9f`YSJ*D:X?Kosxx:ca_\YTL+J:X@Lrq
Steel drum=9JG@,02:DPX^elvx9`]XQH-@/9Dnsxxx9b`][XTL-D07Ejot
Upright bass=6KIA+269?DIRZZ]a6YXXPF+@3@ALZ]_c7```_\RH,D3ABM^a
Finger bass=7QME-019:@BKS`ii7[YVRK-B/;ACM]ek8edb_\VN.F0<CEP`
Synth bass=7TQL+9347;=CKZkx5eb]WM,M2;<AKZkx7kigeebR,O4;@N^o
Reese bass=7WSL+2368:?IXhxx7nibZP,M17:FTdxx6wuqomj`,R3>IWgx
Steel guitar=8VQH.004<:>BHO[i9][XTM.D.6<;CHTe9hfda^XP/H/8?AO]
Clean guitar=9RNF+059:=@FNWft9\ZWSL,D0C9@GP]o:hfda]WN,H1F?JWi
Muted guitar=;ID<,0/88>BIRY_b<TROJA,:.9?BKX`b<[YWZUND,>0<HNZ^
Harp=8OKD*768:?AGNVar8^[WRI+D6;=@GNZi:ec`]YTK+G6=BGRb
Koto=;YSI242124<=DKRd;_]YTM3D1525?CM`:jfcbd[P3G1649Fc
Sitar=9a[O2332396:=BHa8fdb^W2M15389?EP6xwtokd[2S165<@O
Violin=;d^R/.259<<GP_fk9xwph[+V4;>=GP\m8xxxxxti.]25:HRa
Cello=;keU2.059@@FPQVs9uvoj]+X4@?CMQRi9xxxxxvj+b4@JO[l
Pizzicato=9FC;*346<@DLS\_d9ROLHA+;2;=DMYdi:\[ZWSND+?4@DP_f
Short strings=9eWL//359;>BHOZm;lildZ-P078<BITe9xxxxwoe-Y29=EPb
Tremolo strings=7ZTG.0157;=AGNZl6mig`T,K2::?EKVh6xwvtqma,V3:>FPc
Voices ooh=6xxqD70,87LMU]dp6xxxxo/Y-7ELS\cn5xxxxxxv+l9DERYd
Trumpet=:aZP.454337>JP[k9ssri[0P033:FMVo5xxxxxui.[/;?JTe
Low brass=5ibX000558:?GSdx6xsoj`,T199>HUhx5xxxxxwl,c3:@L\q
Clarinet=<aWI*D37:9?xxxxx9upkgY,V4E6:@xxt:xxxxwrf,Z5H7<BV
Pan flute=9c]L)=9@?Dxxxxxx9vppi]*F9B@Cxxxx9xxxxxvk+F9A@Dqq
Whistle lead=:VPK)CJemtxxxxxx9kheaR*RD^xxxxxx9xxwxplb*aDXxxxx
Square lead==ROJ*J49<<>AELXm9lf_XO+L5H9>AISg6xxtmfaX+U6D;EPf
Saw lead=9TQJ+558:=>ADHRf9okfaY-O198;?CL_8sqnieb[,Q38:?H\
Super saw=7SOG,1468:<?BFKU7ke_XN-J087:>AFO5xxxtrp_-S38:>DM
Synth brass=5`YO-1257:;>CKWr6jli^W-M0869?GSj4xxxxxsf-\28;DPi
Warm pad=;xl^,5148<AHSbxx9xxxuj,c2:;AJTdw8xxxxxxu,o5?FThu
Glass pad=5nl`+287;Oxxxxxx5sxxti,e17>@xxxx4xxxxxxq-l37?@tg
Dark pad=;rj^+33:<CJLKILr:xmxem+c4BFLJHXw8xxxxxxp+h9GMLLd
Sweep pad=9sf^-233678>KZkx8xxvrj-d175:HUdw5xxxxxxs-m18CSdx
Real piano=:dOD44..8>>Odpwx:jk`JA.;-BAPcntx;gXLOF?A+KDK]jov
Rhodes=6WNG*54ALYgigxxx9WTRLH*F:PU`iqxx:m^[YSRO*LIZ\puu
Double bass=<PF1,13<;CFQX`hs?MS=;;+>3>GIW_fpA[MMQ=<;+<4<GKW`
Soul strings=<[e_D/1/59AEMXbh?mokfZ;G,498AOah<wsbY]WO0H145CVX
Horn section=:f^Z<350325=DKV`9`^cbY2O/926AJX]8nonoed`0P/9<@JQ
Alto sax=9ihlc09/34>=AFQX9jknkh^H-665@DRW8srsrnnmQW,=:BIQ
Muted trumpet=9PF@+8=E<2;DX[]p9ZTSLE,N8GE4=FZ_6c`[VQ[`=_4/9@LQ
Jazz guitar=?f[Q60.1:<@O[_ot>f[XPH-E.<;:MT^d>`\YTOK@+<;><O\[
Electric guitar=>OKF1/503:<?ST[c=SRQNL1E0544;DVW;loni\YM0G617ETQ
Palm mute=EID>4120158@XahmGHGFCA/:/349FVmxFWWVTPLA,:55AUgo
Acoustic guitar==b`]J1.248>>MHP\=^]]\L,H548>EBDR;\[][MMK/=27>7FK
Electric bass=:TQF0-17CATMO^do;c[TOI,H/<@K^]el<txg]VRL-L0=CNa`
Fiddle=;gefH@-3477<K[Xh;rpqh^/P-;@<@J]a7bhnpmIP5I751=LQ
Pedal steel=:b_V0.324?LR^dqt9jjk_`1Y/645=G[^8xtopjee/d545<OU
Steel bend=:ZUH0.423=IMY`op9efg^X1=0545<G[]8tommhdW/I465;QU
Slide bass=:TSB0-16CBVMO^dq;a[SLG,:/;BL`]gn<xsd[UPK-81=FOb`
Slide 808=7VTM*68?FQ]abhpx7h`ZY\*;:AHUbgnp:igc^[[]+<=@JYgr
Slide 808 dirty=8RPN*748<BKTckqx8b[VUZ+;5<;ENYjr:fd`[WX[+=7<=GQ`
Round bass=8RLE*757=@EO]out9XUPLG,G1;;BHP^o<hd^XTPI+G34;BHQ
Grand piano=6^XU-23374:>IWmv5\USEJ-=/6:>ETbo8XPPGLHC+E=@L_kp
Felt piano=6`]V-23375<FXmxx5_WTEI-=/7=GUlxx8XPPGLHD+G?G\wxx
FM keys=9PLG-31298>@NT_f9[WUSM.G0B2:@EGS8ca`cb^U.H1E4=FM
Vibraphone=6xxqGlRBL+IRYhai8usnmc+RJ?L5SU`b:xxxxxl_+SS=_Ygm
Night bells=7UUU*K9:;C>BLSen8\XXXY*O<<=CBDMW9j_bab^X+O;<CDZa
Thumb piano=>WYS7<64-F8G;IPY@icaYO*>9PDXNSR[?_YVIB46,;FE>FJR
Concert harp=9`WS-014@FNUafow;tpp^R*>8DCNSais9uppkJD;+E6B?N][
Analog pluck=6F0/-275:<@CHSeh6RMI=-/749<@EM_e7[YVTPD./76<@JY_
Real flute==^WK/./:<HIU`fsx9xwsl_1O,6;CMT^f:xvvvogY+H5BPZbh
Ocarina==[UJ)IOUepvxxxxx9ptlgW*ONWaosxxx9xxxxxob*SLYbhpw
Spiccato=9ujV2315269:CKR\9xvsnE-A0=9=DT^g5tssqeQF0E074DR]
Plucked strings=>gcS,213<@IU`prw>xxocC.B.>>FPaip>pomicF9,<4<@K]f
Brass hits=>sfZC5302469=CHR=edie[;I-915:@CK=tkihga\?L.169<?
Night pad=6Y1/,4578>KTQRW_7jihK-/e3<CQSU^k6wwxwuZ-0b4>KTYa
Dark choir=4xwm;;2,78EMQV\g4xsxpj-b.9CJPV]h4xxxurke+\BKRXal
Vinyl=L<77310368:<EUanNPD>885324688:CPMsdRF>;86335889;
Live acoustic=@UTTE43.1<>@EFPY@XWVWI-D077:>DPU>a^ZTDEH5?0785AP
Live electric=?PLG2/151;=DQZ_k?VSQPJ2H2453;@OY>`^aYROK2A9375?Q
Live fiddle=AhfdH@-3477<J[[i@ojkeX.=1848<HVZ>mnnocQM2M533<JP
Banjo=A`RTQ5.03:>CDMYdBb\\YC02-78BPUcnBd]VUWHB,J;ACHQ]
Live steel=:eaV0.324@MS_eru:toja\0Z1254@K_k8xroledg4b8256CT
Electric guitar, amp==g_O2/824778=Lex;g^TTU3K27536D\x9pead`^V4J506D\x
Palm mute, amp=CdWH4.401466=KbxCnbTIG0E/4228HcxCh^OEDOK+D357E_x
"""
