# Local write history — FC44 - Storage Lv2

Exported block number: 52. Source: `plc-13-fc97c05088f54e66a4ecd7c34e2fdc0d.gz`.

114 locals; 154 write sites; 15 locals have multiple writes.

## Reading the history

- At block entry, Boolean locals start FALSE and numeric locals start 0, as requested. This is an analysis assumption, not inferred PLC initialization.
- Networks follow position; elements follow exported executionOrder. Every write has a separate version.
- Conditional writes retain the previous version when disabled. Ordinary coils write their Boolean input, including FALSE.
- Timer history, edge history, external signal values, called-block outputs, and runtime ENO failures are not guessed.
- Numeric expressions are mathematical expressions; PLC-specific overflow, rounding and conversion behavior are not simulated.
- Scalar MOVE is treated as a copy when enabled. Indirect access faults and overlapping memory aliases are not simulated.
- Analysis covers the exported block body. Writes through external aliases, pointer side effects and unexported called-block implementations are not inferred.

Write IDs (`w...`) refer to the ordered version history. `EXPR[v...]`, timer/call/ENO references are defined in the JSON expression graph. Local reads in JSON retain the value version reaching each read.

## `#i_b`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0008 | 2 / 209 | MOVE | 21 | true | 21 |

## `#i_L`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0007 | 2 / 208 | MOVE | 2 | true | 2 |

## `#i_b2`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0009 | 2 / 210 | SUB | 20 | true | 20 |

## `#Activate_Flap`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0241 | 34 / 293 | Coil | ((SR latch N34.E292[v02543])) | true | #Activate_Flap@w0241 (runtime-dependent) |

## `#Holder_UP`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0253 | 39 / 31 | Coil | ((SR latch N39.E30[v02710])) | true | #Holder_UP@w0253 (runtime-dependent) |

## `#DP_Open`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0005 | 2 / 206 | MOVE | 575.0 | true | 575.0 |

## `#DP_Close`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0006 | 2 / 207 | MOVE | 650.0 | true | 650.0 |

## `#DP_Pos`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0004 | 2 / 205 | MOVE | "M-Vertical-Manipulator-460/01-MASTER".Act_pos | true | #DP_Pos@w0004 (runtime-dependent) |

## `#Board_ON`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0034 | 4 / 116 | Coil | (((((((((true AND EXPR[v00061]))) AND TRUE))) AND "Board_Data".DP[21].ON))) | true | #Board_ON@w0034 (runtime-dependent) |

## `#"Flap-is-DOWN"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0247 | 35 / 38 | Coil | (((((((SR latch N35.E35[v02598])))) AND i-r-Lv2-flap-down))) | true | #"Flap-is-DOWN"@w0247 (runtime-dependent) |

## `#Next_Board_ON`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0040 | 4 / 38 | Coil | (((((((((true AND EXPR[v00061]))) AND TRUE))) AND "Board_Data".DP[20].ON))) | true | #Next_Board_ON@w0040 (runtime-dependent) |

## `#"S3-Standstill"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0013 | 2 / 94 | Coil | ((TON TON-StandStill-S3-L2.Q[v00086])) | true | #"S3-Standstill"@w0013 (runtime-dependent) |

## `#Space_between`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0068 | 8 / 45 | MOVE | "Storage".Level[2].Set_Gap | (((true AND #Gaps_Enabled@w0033))) | #Space_between@w0068 (runtime-dependent) |

## `#End_S3_Sensor`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0051 | 5 / 179 | Storage_Sens_Filters | Storage_Sens_Filters N5.E179.Q-END-S3[v00323] | (((true AND TRUE))) | #End_S3_Sensor@w0051 (runtime-dependent) |

## `#Start_S2_Sensor`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0048 | 5 / 179 | Storage_Sens_Filters | Storage_Sens_Filters N5.E179.Q-Start-S2[v00314] | (((true AND TRUE))) | #Start_S2_Sensor@w0048 (runtime-dependent) |

## `#End_S2_Sensor`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0049 | 5 / 179 | Storage_Sens_Filters | Storage_Sens_Filters N5.E179.Q-END-S2[v00317] | (((true AND TRUE))) | #End_S2_Sensor@w0049 (runtime-dependent) |

## `#Start_S3_Sensor`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0050 | 5 / 179 | Storage_Sens_Filters | Storage_Sens_Filters N5.E179.Q-START-S3[v00320] | (((true AND TRUE))) | #Start_S3_Sensor@w0050 (runtime-dependent) |

## `#On_Holder`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0047 | 5 / 179 | Storage_Sens_Filters | Storage_Sens_Filters N5.E179.Q-On-Holder[v00311] | (((true AND TRUE))) | #On_Holder@w0047 (runtime-dependent) |

## `#S1_Sensor_Full`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0046 | 5 / 179 | Storage_Sens_Filters | Storage_Sens_Filters N5.E179.Q-S1[v00308] | (((true AND TRUE))) | #S1_Sensor_Full@w0046 (runtime-dependent) |

## `#"S2-Empty"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0219 | 31 / 72 | Coil | ((TONR TonR-S2-Empty-L2.Q[v02294])) | true | #"S2-Empty"@w0219 (runtime-dependent) |

## `#"Sensors-Empty-S2"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0204 | 30 / 34 | Coil | (((((((((EXPR[v00064]) AND NOT (EXPR[v00316])))) AND NOT (#End_S2_Sensor@w0049)))))) | true | #"Sensors-Empty-S2"@w0204 (runtime-dependent) |

## `#Layer_Width`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0071 | 8 / 183 | ADD | ("Storage_Data_NEW".Lagger_Lv_S2[2].Dimensions.Width + #ActGap_S2@w0069) | (true AND ADD N8.E183.ENO[v00456]) | #Layer_Width@w0071 (runtime-dependent) |
| w0072 | 8 / 185 | ADD | ("Data".CURRENT.Order.Width + #Space_between@w0068) | (((((((((EXPR[v00457])) AND "Storage".Level[2].S2_EMPTY))) AND ("Data".CURRENT.Order.Width <> 0.0)))) AND ADD N8.E185.ENO[v00472]) | #Layer_Width@w0072 (runtime-dependent) |

## `#Move_for_emptying_S3`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0266 | 46 / 66 | Coil | (((((((((EXPR[v02914] AND EXPR[v02912]))) AND ("Storage".Emptying.Active_Lv == 2)))) AND #data_OK@w0262))) | true | #Move_for_emptying_S3@w0266 (runtime-dependent) |

## `#Chains_running`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0207 | 30 / 154 | Coil | (((((((((EXPR[v00064]) AND NOT (EXPR[v00081]))) OR (((EXPR[v00064]) AND NOT (EXPR[v00338])))))) AND NOT (#"S3-Standstill"@w0013)))) | true | #Chains_running@w0207 (runtime-dependent) |

## `#data_OK`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0262 | 42 / 27 | Coil | (((((((((EXPR[v02809] OR EXPR[v02810]))) AND ("Stacking ---> Sorting".Order.ID == "Storage_Data_NEW".Lagger_Lv_S3[2].Dimensions.ID)))) AND ("Stacking ---> Sorting".Order.Pack_ID == "Storage_Data_NEW".Lagger_Lv_S3[2].Dimensions.Pack_ID)))) | true | #data_OK@w0262 (runtime-dependent) |

## `#"S2-Standstill"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0012 | 2 / 79 | Coil | ((TON TON-StandStill-S2-L2.Q[v00078])) | true | #"S2-Standstill"@w0012 (runtime-dependent) |

## `#Occupied_Space`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0158 | 24 / 22 | MUL | (#Layer_Width@w0072 * "Storage_Data_NEW".Lagger_Lv_S2[2].Num) | (true AND MUL N24.E22.ENO[v01826]) | #Occupied_Space@w0158 (runtime-dependent) |

## `#shift_data`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0239 | 34 / 61 | Coil | (((((((((EXPR[v02503]) AND NOT (EXPR[v00326]))) OR (((EXPR[v02500]) AND NOT (EXPR[v02436]))) OR (((EXPR[v02508]) AND NOT (EXPR[v01890])))))) AND #Board_ON@w0034))) | true | #shift_data@w0239 (runtime-dependent) |

## `#"Sensors-Empty-S3"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0206 | 30 / 314 | Coil | (((((((((EXPR[v00064]) AND NOT (EXPR[v00322])))) AND NOT (#End_S3_Sensor@w0051)))))) | true | #"Sensors-Empty-S3"@w0206 (runtime-dependent) |

## `#Present_Board_Destination`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0035 | 4 / 94 | MOVE | "Board_Data".DP[21].Destination | ((((((true AND TRUE))) AND TRUE))) | #Present_Board_Destination@w0035 (runtime-dependent) |

## `#Next_Board_Destination`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0041 | 4 / 106 | MOVE | "Board_Data".DP[20].Destination | ((((((true AND TRUE))) AND TRUE))) | #Next_Board_Destination@w0041 (runtime-dependent) |

## `#Space_for_lam`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0063 | 8 / 258 | MOVE | "Storage".Size[2] | (((true AND TRUE))) | #Space_for_lam@w0063 (runtime-dependent) |
| w0066 | 8 / 109 | MOVE | #S2_Length@w0064 | ((((((true AND TRUE))) AND NOT ("Storage".Level[2]."Move_Together_S2&S3")))) | #Space_for_lam@w0066 (runtime-dependent) |
| w0067 | 8 / 264 | MOVE | "Storage".Size[2] | ((NOT (((((((EXPR[v00064]) AND NOT (EXPR[v00338]))))))))) | #Space_for_lam@w0067 (runtime-dependent) |

## `#"S2-Empty-Move-Full"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0222 | 31 / 78 | Coil | (((((((((EXPR[v02314] AND EXPR[v02315]))) AND "Storage".Level[#i_L].END_S3@w0202))) AND #"Sensors-Empty-S2"@w0204))) | true | #"S2-Empty-Move-Full"@w0222 (runtime-dependent) |

## `#Move_for_emptying_S2`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0267 | 46 / 30 | Coil | (((((((((EXPR[v02931] AND EXPR[v00017]))) AND "Storage".Level[#i_L]."Move_Together_S2&S3"@w0264))) AND "Storage".Level[#i_L].S2_FULL@w0235))) | true | #Move_for_emptying_S2@w0267 (runtime-dependent) |

## `#"Data-S2&S3-Same"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0263 | 43 / 43 | Coil | ((((((true AND ("Storage_Data_NEW".Lagger_Lv_S2[2].Dimensions == "Storage_Data_NEW".Lagger_Lv_S3[2].Dimensions)))) AND ("Storage_Data_NEW".Lagger_Lv_S3[2].Dimensions <> "Layer_Data".NULL.Dimensions)))) | true | #"Data-S2&S3-Same"@w0263 (runtime-dependent) |

## `#FullFakeFull`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0141 | 16 / 31 | Coil | (((((((((true AND EXPR[v00061]))) AND "Storage".Level[#i_L].FakeFULL@w0140))) AND NOT ("Storage".Level[#i_L].Lamellas_OTW@w0132)))) | true | #FullFakeFull@w0141 (runtime-dependent) |

## `#S3Empty`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0231 | 31 / 92 | ADD | ("Storage".Level[#i_L].Emptying_Started_POS@w0224 + "Storage".Level[#i_L].Empty_Add@w0229) | ((((true AND TRUE))) AND ADD N31.E92.ENO[v02396]) | #S3Empty@w0231 (runtime-dependent) |

## `#Set_Lv_Full_Prod_Othr`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0155 | 22 / 44 | Coil | ((NOT (((((((EXPR[v01792] AND EXPR[v01791]))) AND NOT (#"Set_Full_NewLength/StandStill"@w0154))))))) | true | #Set_Lv_Full_Prod_Othr@w0155 (runtime-dependent) |

## `#"SlowedDown-S2"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0314 | 60 / 25 | Coil | (((((((((true AND EXPR[v00061]))) AND CALCULATE N60.E23.ENO[v03511]))) AND (smr@w0313 > 25.0)))) | true | #"SlowedDown-S2"@w0314 (runtime-dependent) |

## `#ActGap_S2`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0069 | 8 / 150 | MOVE | "Storage".Level[2].Act_Gap | (((true AND "Storage".Level[2].Was_Filled_wGaps_S2))) | #ActGap_S2@w0069 (runtime-dependent) |

## `#NrOfLamAtHolder`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0251 | 38 / 22 | DIV | (360.0 / "Data".CURRENT.Order.Width) | (true AND DIV N38.E22.ENO[v02659]) | #NrOfLamAtHolder@w0251 (runtime-dependent) |

## `#MoveFurther`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0274 | 50 / 57 | Coil | (((((((((EXPR[v03060]) AND NOT (EXPR[v02436]))) OR (((EXPR[v03060]) AND NOT (EXPR[v02206])))))) AND NOT ("Storage".Level[#i_L].Was_Filled_wGaps_S2@w0210)))) | true | #MoveFurther@w0274 (runtime-dependent) |

## `#PosDifference`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0297 | 58 / 25 | ABS | ABS(smr@w0296) | (((((((((EXPR[v03334])) AND ("Storage".Level[#i_L].Set_Pos_S2@w0279 >= #Layer_Width@w0072)))) AND SUB N58.E24.ENO[v03342]))) AND ABS N58.E25.ENO[v03349]) | #PosDifference@w0297 (runtime-dependent) |

## `#TooMuchFIX`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0310 | 59 / 105 | MUL | (#Layer_Width@w0072 * 0.9) | ((((true AND TRUE))) AND MUL N59.E105.ENO[v03462]) | #TooMuchFIX@w0310 (runtime-dependent) |

## `#"Tp-Fixing"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0295 | 57 / 172 | Coil | ((TON TON-TP-FIX-L2.Q[v03330])) | true | #"Tp-Fixing"@w0295 (runtime-dependent) |

## `#"AlwForS2&S3"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0265 | 44 / 56 | Coil | (((((((((true AND EXPR[v02872]))) AND #"Data-S2&S3-Same"@w0263))) AND NOT ("Storage".Level[2].Emptying)))) | true | #"AlwForS2&S3"@w0265 (runtime-dependent) |

## `#"Chains-Empty"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0218 | 31 / 61 | Coil | ((TONR TonR-Empty-S3-L2.Q[v02274])) | true | #"Chains-Empty"@w0218 (runtime-dependent) |

## `#Act_Pos_S2`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0010 | 2 / 41 | MOVE | "Mem".Lagger_Lv2.S2_ActPos | (((true AND TRUE))) | #Act_Pos_S2@w0010 (runtime-dependent) |

## `#Act_Pos_S3`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0011 | 2 / 63 | MOVE | "Mem".Lagger_Lv2.S3_ActPos | (((((true AND TRUE))))) | #Act_Pos_S3@w0011 (runtime-dependent) |

## `#S2Empty`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0233 | 31 / 96 | ADD | ("Storage".Level[#i_L].Emptying_Started_POS@w0224 + "Storage".Level[#i_L].Empty_Add_S2@w0230) | ((((true AND TRUE))) AND ADD N31.E96.ENO[v02411]) | #S2Empty@w0233 (runtime-dependent) |

## `#"Flap-is-UP"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0249 | 35 / 42 | Coil | (((((((NOT ((EXPR[v02601])))))) AND i-r-Lv2-flap-up))) | true | #"Flap-is-UP"@w0249 (runtime-dependent) |

## `#"Holder-is-DOWN"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0259 | 40 / 38 | Coil | (((((((NOT ((EXPR[v02767])))))) AND NOT (i-r-Lv2-holder-up)))) | true | #"Holder-is-DOWN"@w0259 (runtime-dependent) |

## `#"Holder-is-UP"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0261 | 40 / 41 | Coil | (((((((SR latch N40.E34[v02764])))) AND i-r-Lv2-holder-up))) | true | #"Holder-is-UP"@w0261 (runtime-dependent) |

## `#"FakeFull-OTW"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0134 | 16 / 41 | Coil | (((((((((true AND EXPR[v00061]))) AND MUL N16.E43.ENO[v01209]))) AND (smr@w0133 >= #Space_for_lam@w0067)))) | true | #"FakeFull-OTW"@w0134 (runtime-dependent) |

## `#Area_Storage_ON`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0001 | 1 / 31 | Coil | ((((((true AND m-Area-A33))) AND m-Area-A34))) | true | #Area_Storage_ON@w0001 (runtime-dependent) |

## `#Auto_Storage_ON`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0002 | 1 / 51 | Coil | ((((((true AND m-Auto-A33))) AND m-Auto-A34))) | true | #Auto_Storage_ON@w0002 (runtime-dependent) |

## `#Auto_Delay_Storage_ON`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0003 | 1 / 62 | Coil | ((((((true AND m-Auto-A33-Delay))) AND m-Auto-A34-Delay))) | true | #Auto_Delay_Storage_ON@w0003 (runtime-dependent) |

## `#S3_Acc`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0052 | 6 / 22 | MOVE | "Storage"."S2&3_AccDcc".Emptying_Acc | ((((((true AND TRUE))) AND "Storage".Level[2].Emptying))) | #S3_Acc@w0052 (runtime-dependent) |
| w0056 | 6 / 73 | MOVE | "Storage"."S2&3_AccDcc".Loading_Acc | ((((((true AND TRUE))) AND NOT ("Storage".Level[2].Emptying)))) | #S3_Acc@w0056 (runtime-dependent) |

## `#S2_Acc`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0054 | 6 / 51 | MOVE | "Storage"."S2&3_AccDcc".Emptying_Acc | (((((((((EXPR[v00334]))) AND "Storage".Level[2]."Move_Together_S2&S3"))) AND "Storage".Level[2].S2_FULL))) | #S2_Acc@w0054 (runtime-dependent) |
| w0057 | 6 / 73 | MOVE | "Storage"."S2&3_AccDcc".Loading_Acc | ((((((true AND TRUE))) AND NOT ("Storage".Level[2].Emptying)))) | #S2_Acc@w0057 (runtime-dependent) |
| w0060 | 6 / 92 | MOVE | "Storage"."S2&3_AccDcc".Loading_Acc | (((((((((true AND EXPR[v00061]))) AND "Storage".Level[2].Emptying))) AND NOT ("Storage".Level[2]."Move_Together_S2&S3")))) | #S2_Acc@w0060 (runtime-dependent) |

## `#S3_Dcc`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0053 | 6 / 35 | MOVE | "Storage"."S2&3_AccDcc".Emptying_Dcc | ((((((((true AND TRUE))) AND "Storage".Level[2].Emptying))))) | #S3_Dcc@w0053 (runtime-dependent) |
| w0058 | 6 / 74 | MOVE | "Storage"."S2&3_AccDcc".Loading_Dcc | ((((((((true AND TRUE))) AND NOT ("Storage".Level[2].Emptying)))))) | #S3_Dcc@w0058 (runtime-dependent) |

## `#S2_Dcc`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0055 | 6 / 58 | MOVE | "Storage"."S2&3_AccDcc".Emptying_Dcc | (((((((((EXPR[v00339]) AND "Storage".Level[2]."Move_Together_S2&S3"))) AND "Storage".Level[2].S2_FULL))))) | #S2_Dcc@w0055 (runtime-dependent) |
| w0059 | 6 / 74 | MOVE | "Storage"."S2&3_AccDcc".Loading_Dcc | ((((((((true AND TRUE))) AND NOT ("Storage".Level[2].Emptying)))))) | #S2_Dcc@w0059 (runtime-dependent) |
| w0061 | 6 / 93 | MOVE | "Storage"."S2&3_AccDcc".Loading_Dcc | (((((((((EXPR[v00064]) AND "Storage".Level[2].Emptying))) AND NOT ("Storage".Level[2]."Move_Together_S2&S3")))))) | #S2_Dcc@w0061 (runtime-dependent) |

## `#"Chains&Belts-OK"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0062 | 7 / 41 | Coil | ((TOF TOF-Chains-Running-L2.Q[v00410])) | true | #"Chains&Belts-OK"@w0062 (runtime-dependent) |

## `#TP_FIX`

Assumed initial value: `false`.

No explicit write found. The assumed initial value is retained.

## `#S3_Length`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0065 | 8 / 229 | MOVE | 18500.0 | (((((true AND TRUE))))) | #S3_Length@w0065 (runtime-dependent) |

## `#S2_Length`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0064 | 8 / 228 | MOVE | 13500.0 | (((true AND TRUE))) | #S2_Length@w0064 (runtime-dependent) |

## `#Set_Lv_Full`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0157 | 23 / 37 | Coil | (((((true AND #Set_Lv_Full_Prod_Othr@w0155)) OR ((true AND #FullFakeFull@w0141)) OR ((true AND "Storage".Filling.Set_Full_othr_Empty[2])) OR (P_TRIG N23.E39[v01813])))) | true | #Set_Lv_Full@w0157 (runtime-dependent) |

## `#NoLamOTW_10s`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0142 | 17 / 24 | Coil | ((TON TON-No-Lam-OTW-L2.Q[v01300])) | true | #NoLamOTW_10s@w0142 (runtime-dependent) |

## `#Move_For_Full_Delay`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0143 | 17 / 25 | MOVE | "T#1s" | ((((TON TON-No-Lam-OTW-L2.Q[v01300])))) | #Move_For_Full_Delay@w0143 (runtime-dependent) |
| w0144 | 17 / 27 | MOVE | "T#10s" | ((NOT (((((((EXPR[v01300]))))))))) | #Move_For_Full_Delay@w0144 (runtime-dependent) |

## `#Occupied_Space_S3`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0162 | 25 / 22 | MUL | (#Layer_Width_S3@w0161 * "Storage_Data_NEW".Lagger_Lv_S3[2].Num) | ((((true AND ADD N25.E21.ENO[v01868]))) AND MUL N25.E22.ENO[v01876]) | #Occupied_Space_S3@w0162 (runtime-dependent) |

## `#Layer_Width_S3`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0161 | 25 / 21 | ADD | ("Storage_Data_NEW".Lagger_Lv_S3[2].Dimensions.Width + #ActGap_S3@w0070) | (true AND ADD N25.E21.ENO[v01868]) | #Layer_Width_S3@w0161 (runtime-dependent) |

## `#HaveToUseLeftOver`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0084 | 10 / 118 | Coil | (((((NOT ((((EXPR[v00604] AND EXPR[v00605])))))) AND MUL N10.E80.ENO[v00613]))) | true | #HaveToUseLeftOver@w0084 (runtime-dependent) |

## `#HowManyPckg_1_Lvl`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0077 | 10 / 39 | FLOOR | FLOOR(smr@w0076) | (((((((true AND (#HowManyLamellasFIT@w0075 <> 0)))) AND DIV N10.E38.ENO[v00502]))) AND FLOOR N10.E39.ENO[v00509]) | #HowManyPckg_1_Lvl@w0077 (runtime-dependent) |
| w0079 | 10 / 58 | ADD | (#HowManyPckg_1_Lvl@w0077 + 0.5) | (((((((((EXPR[v00524] AND EXPR[v00523])) OR ((EXPR[v00524] AND EXPR[v00526])) OR ((EXPR[v00524] AND EXPR[v00529]))))) AND (#LeftOver@w0078 >= 0.5)))) AND ADD N10.E58.ENO[v00543]) | #HowManyPckg_1_Lvl@w0079 (runtime-dependent) |
| w0082 | 10 / 260 | MOVE | smr-OP-Max-Nr-Of-Pckg | (((((((((true AND EXPR[v00210]))) AND (smr-OP-Max-Nr-Of-Pckg <> 0.0)))) AND (#HowManyPckg_1_Lvl@w0079 >= smr-OP-Max-Nr-Of-Pckg)))) | #HowManyPckg_1_Lvl@w0082 (runtime-dependent) |

## `#HowManyLam_in_2_LV`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0081 | 10 / 60 | MUL | (smr@w0080 * 2.0) | (((((((((EXPR[v00534])) AND (#LeftOver@w0078 >= 0.5)))) AND MUL N10.E59.ENO[v00548]))) AND MUL N10.E60.ENO[v00556]) | #HowManyLam_in_2_LV@w0081 (runtime-dependent) |

## `#ActGap_S3`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0070 | 8 / 278 | MOVE | "Storage".Level[2].Act_Gap | (((true AND "Storage".Level[2].Was_Filled_wGaps_S3))) | #ActGap_S3@w0070 (runtime-dependent) |

## `#"LamellasNeededLeftOver.1.5"`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0088 | 11 / 57 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0087].Num) | (((((((((EXPR[v00677])) AND "Storage".Level[#i@w0087].FULL))) AND NOT ("Storage".Level[#i@w0087].Has_Pair)))) AND SUB N11.E57.ENO[v00691]) | #"LamellasNeededLeftOver.1.5"@w0088 (runtime-dependent) |
| w0091 | 11 / 63 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0090].Num) | (((((((((EXPR[v00715])) AND "Storage".Level[#i@w0090].FULL))) AND NOT ("Storage".Level[#i@w0090].Has_Pair)))) AND SUB N11.E63.ENO[v00729]) | #"LamellasNeededLeftOver.1.5"@w0091 (runtime-dependent) |
| w0094 | 11 / 69 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0093].Num) | (((((((((EXPR[v00754])) AND "Storage".Level[#i@w0093].FULL))) AND NOT ("Storage".Level[#i@w0093].Has_Pair)))) AND SUB N11.E69.ENO[v00768]) | #"LamellasNeededLeftOver.1.5"@w0094 (runtime-dependent) |
| w0097 | 11 / 75 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0096].Num) | (((((((((EXPR[v00793])) AND "Storage".Level[#i@w0096].FULL))) AND NOT ("Storage".Level[#i@w0096].Has_Pair)))) AND SUB N11.E75.ENO[v00807]) | #"LamellasNeededLeftOver.1.5"@w0097 (runtime-dependent) |
| w0100 | 11 / 81 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0099].Num) | (((((((((EXPR[v00832])) AND "Storage".Level[#i@w0099].FULL))) AND NOT ("Storage".Level[#i@w0099].Has_Pair)))) AND SUB N11.E81.ENO[v00846]) | #"LamellasNeededLeftOver.1.5"@w0100 (runtime-dependent) |

## `#i`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0087 | 11 / 53 | MOVE | 6 | ((((((true AND #HaveToUseLeftOver@w0084))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0087 (runtime-dependent) |
| w0090 | 11 / 59 | MOVE | 1 | ((((((true AND #HaveToUseLeftOver@w0084))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0090 (runtime-dependent) |
| w0093 | 11 / 65 | MOVE | 3 | ((((((true AND #HaveToUseLeftOver@w0084))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0093 (runtime-dependent) |
| w0096 | 11 / 71 | MOVE | 4 | ((((((true AND #HaveToUseLeftOver@w0084))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0096 (runtime-dependent) |
| w0099 | 11 / 77 | MOVE | 5 | ((((((true AND #HaveToUseLeftOver@w0084))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0099 (runtime-dependent) |
| w0105 | 12 / 26 | MOVE | 6 | ((((((true AND #FillUpMax@w0085))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0105 (runtime-dependent) |
| w0108 | 12 / 32 | MOVE | 1 | ((((((true AND #FillUpMax@w0085))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0108 (runtime-dependent) |
| w0111 | 12 / 38 | MOVE | 3 | ((((((true AND #FillUpMax@w0085))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0111 (runtime-dependent) |
| w0114 | 12 / 44 | MOVE | 4 | ((((((true AND #FillUpMax@w0085))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0114 (runtime-dependent) |
| w0117 | 12 / 50 | MOVE | 5 | ((((((true AND #FillUpMax@w0085))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #i@w0117 (runtime-dependent) |

## `#"LamellasNeeded1.5"`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0083 | 10 / 80 | MUL | (#HowManyPckg_1_Lvl@w0082 * #NumOfLamINPCKG@w0028) | (((NOT ((((((EXPR[v00601])) AND (#HowManyPckg_1_Lvl@w0082 <> 7.5))))))) AND MUL N10.E80.ENO[v00613]) | #"LamellasNeeded1.5"@w0083 (runtime-dependent) |
| w0103 | 11 / 92 | MOVE | #"LamellasNeeded1.5"@w0083 | ((((((true AND (#HowManyPckg_1_Lvl@w0082 <> 0.0)))) AND NOT (#"DontFillUpMax1.5"@w0102)))) | #"LamellasNeeded1.5"@w0103 (runtime-dependent) |
| w0104 | 11 / 97 | MOVE | #"LamellasNeededLeftOver.1.5"@w0100 | (((((((((EXPR[v00892] AND EXPR[v00619]))) AND (#HowManyPckg_1_Lvl@w0082 <> 0.0)))) AND NOT ("Storage".Level[2].S2_EMPTY)))) | #"LamellasNeeded1.5"@w0104 (runtime-dependent) |

## `#DontHavetoUseLeftOver`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0123 | 13 / 22 | MUL | (#HowManyPckg_1_Lvl@w0082 * #NumOfLamINPCKG@w0028) | (((((((((EXPR[v01135])) AND NOT (#FillUpMax@w0085)))) AND (#HowManyPckg_1_Lvl@w0082 <> 0.0)))) AND MUL N13.E22.ENO[v01144]) | #DontHavetoUseLeftOver@w0123 (runtime-dependent) |

## `#NumOfLamINPCKG`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0028 | 3 / 24 | MOVE | "PC ---> Sorting_NEW".Lamellas_1Pack[2] | (((true AND TRUE))) | #NumOfLamINPCKG@w0028 (runtime-dependent) |

## `#HowManyLamellasFIT`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0075 | 10 / 23 | DIV | ("Storage".Size[2] / smr@w0074) | (((((((true AND ADD N10.E22.ENO[v00482]))) AND (smr@w0074 <> 0.0)))) AND DIV N10.E23.ENO[v00493]) | #HowManyLamellasFIT@w0075 (runtime-dependent) |

## `#LeftOver`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0078 | 10 / 56 | SUB | (smr@w0076 - #HowManyPckg_1_Lvl@w0077) | (true AND SUB N10.E56.ENO[v00514]) | #LeftOver@w0078 (runtime-dependent) |

## `#"DontFillUpMax1.5"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0102 | 11 / 89 | Coil | ((NOT (((((((EXPR[v00866] AND EXPR[v00865]))) AND NOT ("Storage".Level[6].Needs_Pair_Max_Cap@w0089))))))) | true | #"DontFillUpMax1.5"@w0102 (runtime-dependent) |

## `#NewOnWay`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0145 | 18 / 40 | Coil | ((((NOT (((((EXPR[v01350]) AND (EXPR[v01349] <> EXPR[v00660])))))) OR (NOT (((((EXPR[v01381]) AND (EXPR[v01380] <> EXPR[v00660]))))))))) | true | #NewOnWay@w0145 (runtime-dependent) |

## `#new_lenght_from_rema`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0147 | 18 / 65 | Coil | (((((((((EXPR[v01497] AND EXPR[v00526]))) AND NOT ("PC ---> Sorting_NEW".Order_is_Mixed_Length)))) AND NOT ("PC ---> Sorting_NEW".Order_is_FixL_MixL)))) | true | #new_lenght_from_rema@w0147 (runtime-dependent) |

## `#NewOrder`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0151 | 22 / 452 | Coil | (((((((((EXPR[v01662]) AND (EXPR[v00464] <> EXPR[v00454])))) AND NOT ("PC ---> Sorting_NEW".Order_is_Asymetrical))) OR ((((((EXPR[v01659]) AND TRUE))) AND ("Data".CURRENT.Order.Thickness <> "Storage_Data_NEW".Lagger_Lv_S2[2].Dimensions.Thickness))) OR ((((((EXPR[v01662]) AND "Data".PC_Data_ON))) AND ("Data".CURRENT.Order.ID <> "Storage_Data_NEW".Lagger_Lv_S2[2].Dimensions.Pack_ID)))))) | true | #NewOrder@w0151 (runtime-dependent) |

## `#Set_Lv_Full_New_Order`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0152 | 22 / 24 | Coil | (((((((((EXPR[v01669]) OR (EXPR[v01672]) OR (EXPR[v01679])))))) AND NOT (#NewOnWay@w0145)))) | true | #Set_Lv_Full_New_Order@w0152 (runtime-dependent) |

## `#Set_Full_New_Length`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0153 | 22 / 48 | Coil | (((((((((EXPR[v01721] AND EXPR[v01720]))) AND #new_lenght_from_rema@w0147))) AND NOT (#NewOnWay@w0145)))) | true | #Set_Full_New_Length@w0153 (runtime-dependent) |

## `#"FakeFull-Exact"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0135 | 16 / 66 | Coil | (((((((((true AND EXPR[v00061]))) AND (#LamellasNeeded@w0129 <> 0)))) AND ("Storage".Level[#i_L].Num_Lam_OTW@w0131 == #LamellasNeeded@w0129)))) | true | #"FakeFull-Exact"@w0135 (runtime-dependent) |

## `#L`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0166 | 27 / 65 | MOVE | 1 | (((((((((EXPR[v01928] OR EXPR[v00905]))) AND #"FakeFull-Exact"@w0135))) AND NOT ("Storage".Level[#i_L].Lamellas_OTW@w0132)))) | #L@w0166 (runtime-dependent) |
| w0173 | 27 / 72 | MOVE | 3 | (((((((((EXPR[v01928] OR EXPR[v00905]))) AND #"FakeFull-Exact"@w0135))) AND NOT ("Storage".Level[#i_L].Lamellas_OTW@w0132)))) | #L@w0173 (runtime-dependent) |
| w0180 | 27 / 86 | MOVE | 4 | (((((((((EXPR[v01928] OR EXPR[v00905]))) AND #"FakeFull-Exact"@w0135))) AND NOT ("Storage".Level[#i_L].Lamellas_OTW@w0132)))) | #L@w0180 (runtime-dependent) |
| w0187 | 27 / 100 | MOVE | 5 | (((((((((EXPR[v01928] OR EXPR[v00905]))) AND #"FakeFull-Exact"@w0135))) AND NOT ("Storage".Level[#i_L].Lamellas_OTW@w0132)))) | #L@w0187 (runtime-dependent) |
| w0194 | 27 / 114 | MOVE | 6 | (((((((((EXPR[v01928] OR EXPR[v00905]))) AND #"FakeFull-Exact"@w0135))) AND NOT ("Storage".Level[#i_L].Lamellas_OTW@w0132)))) | #L@w0194 (runtime-dependent) |

## `#reset_overwrite`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0276 | 52 / 188 | Coil | (((((((((true AND EXPR[v03103]))) AND #"S2-Standstill"@w0012))) AND #"S3-Standstill"@w0013))) | true | #reset_overwrite@w0276 (runtime-dependent) |

## `#"sm-eu-Tp_Fix-Lv1"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0299 | 59 / 425 | Coil | ((P_TRIG N59.E424[v03375])) | true | #"sm-eu-Tp_Fix-Lv1"@w0299 (runtime-dependent) |

## `#SetSpeed_S2`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0016 | 2 / 242 | MOVE | "M-L2-S2-470/23"."Fast-speed" | (((((true AND TRUE))))) | #SetSpeed_S2@w0016 (runtime-dependent) |

## `#Act_Speed_S2`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0015 | 2 / 22 | MOVE | "M-L2-S2-470/23"."Actual-speed" | (((true AND TRUE))) | #Act_Speed_S2@w0015 (runtime-dependent) |

## `#Present_Board_Length`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0036 | 4 / 22 | MOVE | "Board_Data".DP[21].Dimensions.Lenght | ((((((true AND TRUE))) AND TRUE))) | #Present_Board_Length@w0036 (runtime-dependent) |

## `#"S1-Standstill"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0014 | 2 / 55 | Coil | ((TON TON-StandStill-S1-L2.Q[v00094])) | true | #"S1-Standstill"@w0014 (runtime-dependent) |

## `#Gaps_Enabled`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0033 | 3 / 57 | Coil | ((((((true AND TRUE))) AND m-Gaps-Enabled))) | true | #Gaps_Enabled@w0033 (runtime-dependent) |

## `#"Set_Full_NewLength/StandStill"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0154 | 22 / 58 | Coil | (((((((((EXPR[v01749]) AND NOT (EXPR[v00170]))) OR (((EXPR[v01776]) AND (EXPR[v01192] > 10)))))) AND NOT (#NewOnWay@w0145)))) | true | #"Set_Full_NewLength/StandStill"@w0154 (runtime-dependent) |

## `#FillUpMax`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0085 | 10 / 62 | Coil | (((true AND (#HowManyPckg_1_Lvl@w0082 < 1.0)))) | true | #FillUpMax@w0085 (runtime-dependent) |

## `#FillUpMAX_NR`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0121 | 12 / 111 | MOVE | #HowManyLamellasFIT@w0075 | (((true AND #"DontFillUpMax0.5"@w0120))) | #FillUpMAX_NR@w0121 (runtime-dependent) |
| w0122 | 12 / 223 | MOVE | #"LamellasNeededLeftOver0.5"@w0118 | ((NOT ((((((true AND #"DontFillUpMax0.5"@w0120)))))))) | #FillUpMAX_NR@w0122 (runtime-dependent) |

## `#"DontFillUpMax0.5"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0120 | 12 / 198 | Coil | (((((((((EXPR[v01110] AND EXPR[v01109]))) AND NOT ("Storage".Level[5]."Needs_Pair_0.5"@w0119)))) AND NOT ("Storage".Level[6]."Needs_Pair_0.5"@w0107)))) | true | #"DontFillUpMax0.5"@w0120 (runtime-dependent) |

## `#"LamellasNeededLeftOver0.5"`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0106 | 12 / 30 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0105].Num) | (((((((((EXPR[v00928])) AND "Storage".Level[#i@w0105].FULL))) AND NOT ("Storage".Level[#i@w0105].Has_Pair)))) AND SUB N12.E30.ENO[v00942]) | #"LamellasNeededLeftOver0.5"@w0106 (runtime-dependent) |
| w0109 | 12 / 36 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0108].Num) | (((((((((EXPR[v00966])) AND "Storage".Level[#i@w0108].FULL))) AND NOT ("Storage".Level[#i@w0108].Has_Pair)))) AND SUB N12.E36.ENO[v00980]) | #"LamellasNeededLeftOver0.5"@w0109 (runtime-dependent) |
| w0112 | 12 / 42 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0111].Num) | (((((((((EXPR[v01004])) AND "Storage".Level[#i@w0111].FULL))) AND NOT ("Storage".Level[#i@w0111].Has_Pair)))) AND SUB N12.E42.ENO[v01018]) | #"LamellasNeededLeftOver0.5"@w0112 (runtime-dependent) |
| w0115 | 12 / 48 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0114].Num) | (((((((((EXPR[v01042])) AND "Storage".Level[#i@w0114].FULL))) AND NOT ("Storage".Level[#i@w0114].Has_Pair)))) AND SUB N12.E48.ENO[v01056]) | #"LamellasNeededLeftOver0.5"@w0115 (runtime-dependent) |
| w0118 | 12 / 54 | SUB | (#HowManyLam_in_2_LV@w0081 - "Storage_Data_NEW".Lagger_Lv_S2[#i@w0117].Num) | (((((((((EXPR[v01080])) AND "Storage".Level[#i@w0117].FULL))) AND NOT ("Storage".Level[#i@w0117].Has_Pair)))) AND SUB N12.E54.ENO[v01094]) | #"LamellasNeededLeftOver0.5"@w0118 (runtime-dependent) |

## `#LamellasNeeded`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0124 | 14 / 44 | MOVE | #FillUpMAX_NR@w0122 | ((((((true AND #"Filling_All_Exact-MAX_Cap"@w0029))) AND #FillUpMax@w0085))) | #LamellasNeeded@w0124 (runtime-dependent) |
| w0125 | 14 / 65 | MOVE | #"LamellasNeeded1.5"@w0104 | ((((((true AND #"Filling_All_Exact-MAX_Cap"@w0029))) AND #HaveToUseLeftOver@w0084))) | #LamellasNeeded@w0125 (runtime-dependent) |
| w0126 | 14 / 72 | MOVE | #DontHavetoUseLeftOver@w0123 | (((((((((true AND EXPR[v00197]))) AND NOT (#FillUpMax@w0085)))) AND NOT (#HaveToUseLeftOver@w0084)))) | #LamellasNeeded@w0126 (runtime-dependent) |
| w0127 | 14 / 105 | MOVE | #DontHavetoUseLeftOver@w0123 | (((true AND #Filling_Exact@w0030))) | #LamellasNeeded@w0127 (runtime-dependent) |
| w0128 | 14 / 92 | MOVE | #DontHavetoUseLeftOver@w0123 | ((((((true AND #Filling_Exact_Bad_Q@w0031))) AND "Storage".Level[#i_L].Is_BadQ_S2@w0022))) | #LamellasNeeded@w0128 (runtime-dependent) |
| w0129 | 14 / 113 | MOVE | 0 | (((true AND "Storage".Level[2].S2_EMPTY))) | #LamellasNeeded@w0129 (runtime-dependent) |

## `#"Filling_All_Exact-MAX_Cap"`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0029 | 3 / 101 | Coil | ((((((((true AND TRUE))) AND "PC ---> Sorting_NEW".Storage_Filling_Exact_Max_Cap)) OR (((((true AND TRUE))) AND op-Loading-Exact-Max-CAP))))) | true | #"Filling_All_Exact-MAX_Cap"@w0029 (runtime-dependent) |

## `#Filling_Exact_Bad_Q`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0031 | 3 / 104 | Coil | ((((((((true AND TRUE))) AND "PC ---> Sorting_NEW".Storage_Bad_Q_Exact)) OR (((((true AND TRUE))) AND op-Loading-BadQ-Exact))))) | true | #Filling_Exact_Bad_Q@w0031 (runtime-dependent) |

## `#DP_ON`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0032 | 3 / 127 | Coil | ((((((true AND TRUE))) AND m-DP-ON))) | true | #DP_ON@w0032 (runtime-dependent) |

## `#Filling_Exact`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0030 | 3 / 134 | Coil | ((((((((true AND TRUE))) AND op-Loading-Exact)) OR (((((true AND TRUE))) AND "PC ---> Sorting_NEW".Order_is_Asymetrical)) OR (((((true AND TRUE))) AND "PC ---> Sorting_NEW".Storage_Filling_EXACT))))) | true | #Filling_Exact@w0030 (runtime-dependent) |

## `#Present_Board_Quality`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0037 | 4 / 130 | MOVE | "Board_Data".DP[21].Dimensions.Quality | ((((((((true AND TRUE))) AND TRUE))))) | #Present_Board_Quality@w0037 (runtime-dependent) |

## `#Present_Board_Thickness`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0038 | 4 / 142 | MOVE | "Board_Data".DP[21].Dimensions.Thickness | ((((((true AND TRUE))) AND TRUE))) | #Present_Board_Thickness@w0038 (runtime-dependent) |

## `#Present_Board_Width`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0039 | 4 / 148 | MOVE | "Board_Data".DP[21].Dimensions.Width | ((((((((true AND TRUE))) AND TRUE))))) | #Present_Board_Width@w0039 (runtime-dependent) |

## `#Next_Board_Length`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0042 | 4 / 154 | MOVE | "Board_Data".DP[20].Dimensions.Lenght | ((((((true AND TRUE))) AND TRUE))) | #Next_Board_Length@w0042 (runtime-dependent) |

## `#Next_Board_Quality`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0043 | 4 / 155 | MOVE | "Board_Data".DP[20].Dimensions.Quality | ((((((((true AND TRUE))) AND TRUE))))) | #Next_Board_Quality@w0043 (runtime-dependent) |

## `#Next_Board_Thickness`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0044 | 4 / 156 | MOVE | "Board_Data".DP[20].Dimensions.Thickness | ((((((true AND TRUE))) AND TRUE))) | #Next_Board_Thickness@w0044 (runtime-dependent) |

## `#Next_Board_Width`

Assumed initial value: `0`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0045 | 4 / 157 | MOVE | "Board_Data".DP[20].Dimensions.Width | ((((((((true AND TRUE))) AND TRUE))))) | #Next_Board_Width@w0045 (runtime-dependent) |

## `#FillUp_S1_Rest`

Assumed initial value: `false`.

| Write | Network / element | Instruction | Value written | Enabled when | Value after |
|---|---|---|---|---|---|
| w0139 | 16 / 270 | Coil | (((((((((EXPR[v01249]) AND MUL N16.E267.ENO[v01252]))) AND (smr@w0137 <= 1500.0)))))) | true | #FillUp_S1_Rest@w0139 (runtime-dependent) |
