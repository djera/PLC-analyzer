package djera.analyzer.program.elements;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import djera.analyzer.program.elements.instructions.*;

public final class ElementRegistry {
    private static final Map<String, Supplier<Element>> FACTORIES = new LinkedHashMap<>();
    static {
        FACTORIES.put("---| |---", NormallyOpenContactElement::new);
        FACTORIES.put("---| / |---", NormallyClosedContactElement::new);
        FACTORIES.put("--|NOT|--", InvertRloElement::new);
        FACTORIES.put("Not", InvertRloElement::new);
        FACTORIES.put("Or", () -> new OrElement(true));
        FACTORIES.put("---( )---", AssignmentElement::new);
        FACTORIES.put("--( / )--", NegateAssignmentElement::new);
        FACTORIES.put("---( R )---", ResetOutputElement::new);
        FACTORIES.put("RCoil", ResetOutputElement::new);
        FACTORIES.put("---( S )---", SetOutputElement::new);
        FACTORIES.put("SCoil", SetOutputElement::new);
        FACTORIES.put("SET_BF", SetBfElement::new);
        FACTORIES.put("RESET_BF", ResetBfElement::new);
        FACTORIES.put("SR", SrElement::new);
        FACTORIES.put("RS", RsElement::new);
        FACTORIES.put("--|P|--", PositiveEdgeContactElement::new);
        FACTORIES.put("PContact", PositiveEdgeContactElement::new);
        FACTORIES.put("--|N|--", NegativeEdgeContactElement::new);
        FACTORIES.put("NContact", NegativeEdgeContactElement::new);
        FACTORIES.put("--(P)--", PositiveEdgeAssignmentElement::new);
        FACTORIES.put("--(N)--", NegativeEdgeAssignmentElement::new);
        FACTORIES.put("P_TRIG", PTrigElement::new);
        FACTORIES.put("PBox", PTrigElement::new);
        FACTORIES.put("N_TRIG", NTrigElement::new);
        FACTORIES.put("NBox", NTrigElement::new);
        FACTORIES.put("R_TRIG", RTrigElement::new);
        FACTORIES.put("F_TRIG", FTrigElement::new);
        FACTORIES.put("TP", TpElement::new);
        FACTORIES.put("TON", TonElement::new);
        FACTORIES.put("TOF", TofElement::new);
        FACTORIES.put("TONR", TonrElement::new);
        FACTORIES.put("---( TP )---", CoilTpElement::new);
        FACTORIES.put("---( TON )---", CoilTonElement::new);
        FACTORIES.put("---( TOF )---", CoilTofElement::new);
        FACTORIES.put("---( TONR )---", CoilTonrElement::new);
        FACTORIES.put("---( RT )---", CoilRtElement::new);
        FACTORIES.put("---( PT )---", CoilPtElement::new);
        FACTORIES.put("S_PULSE", SPulseElement::new);
        FACTORIES.put("S_PEXT", SPextElement::new);
        FACTORIES.put("S_ODT", SOdtElement::new);
        FACTORIES.put("S_ODTS", SOdtsElement::new);
        FACTORIES.put("S_OFFDT", SOffdtElement::new);
        FACTORIES.put("---( SP )", CoilSpElement::new);
        FACTORIES.put("Sp", CoilSpElement::new);
        FACTORIES.put("SP", CoilSpElement::new);
        FACTORIES.put("---( SE )", CoilSeElement::new);
        FACTORIES.put("---( SD )", CoilSdElement::new);
        FACTORIES.put("---( SS )", CoilSsElement::new);
        FACTORIES.put("---( SF )", CoilSfElement::new);
        FACTORIES.put("Sd", CoilSdElement::new);
        FACTORIES.put("SD", CoilSdElement::new);
        FACTORIES.put("Sf", CoilSfElement::new);
        FACTORIES.put("SF", CoilSfElement::new);
        FACTORIES.put("CTU", CtuElement::new);
        FACTORIES.put("CTD", CtdElement::new);
        FACTORIES.put("CTUD", CtudElement::new);
        FACTORIES.put("S_CU", SCuElement::new);
        FACTORIES.put("S_CD", SCdElement::new);
        FACTORIES.put("S_CUD", SCudElement::new);
        FACTORIES.put("---( SC )", CoilScElement::new);
        FACTORIES.put("---( CU )", CoilCuElement::new);
        FACTORIES.put("---( CD )", CoilCdElement::new);
        FACTORIES.put("CMP ==", EqualElement::new);
        FACTORIES.put("Eq", EqualElement::new);
        FACTORIES.put("CMP <>", NotEqualElement::new);
        FACTORIES.put("NE", NotEqualElement::new);
        FACTORIES.put("CMP >=", GreaterOrEqualElement::new);
        FACTORIES.put("Ge", GreaterOrEqualElement::new);
        FACTORIES.put("CMP <=", LessOrEqualElement::new);
        FACTORIES.put("Le", LessOrEqualElement::new);
        FACTORIES.put("CMP >", GreaterThanElement::new);
        FACTORIES.put("Gt", GreaterThanElement::new);
        FACTORIES.put("CMP <", LessThanElement::new);
        FACTORIES.put("Lt", LessThanElement::new);
        FACTORIES.put("IN_RANGE", InRangeElement::new);
        FACTORIES.put("InRange", InRangeElement::new);
        FACTORIES.put("OUT_RANGE", OutRangeElement::new);
        FACTORIES.put("OutRange", OutRangeElement::new);
        FACTORIES.put("----I OK I----", CheckValidityElement::new);
        FACTORIES.put("----I NOT_OK I----", CheckInvalidityElement::new);
        FACTORIES.put("EQ_Type", EqTypeElement::new);
        FACTORIES.put("NE_Type", NeTypeElement::new);
        FACTORIES.put("EQ_ElemType", EqElemTypeElement::new);
        FACTORIES.put("NE_ElemType", NeElemTypeElement::new);
        FACTORIES.put("IS_NULL", IsNullElement::new);
        FACTORIES.put("NOT_NULL", NotNullElement::new);
        FACTORIES.put("IS_ARRAY", IsArrayElement::new);
        FACTORIES.put("EQ_TypeOfDB", EqTypeOfDBElement::new);
        FACTORIES.put("NE_TypeOfDB", NeTypeOfDBElement::new);
        FACTORIES.put("CALCULATE", CalculateElement::new);
        FACTORIES.put("Calc", CalculateElement::new);
        FACTORIES.put("ADD", AddElement::new);
        FACTORIES.put("SUB", SubElement::new);
        FACTORIES.put("MUL", MulElement::new);
        FACTORIES.put("DIV", DivElement::new);
        FACTORIES.put("MOD", ModElement::new);
        FACTORIES.put("NEG", NegElement::new);
        FACTORIES.put("INC", IncElement::new);
        FACTORIES.put("DEC", DecElement::new);
        FACTORIES.put("ABS", AbsElement::new);
        FACTORIES.put("MIN", MinElement::new);
        FACTORIES.put("MAX", MaxElement::new);
        FACTORIES.put("LIMIT", LimitElement::new);
        FACTORIES.put("SQR", SqrElement::new);
        FACTORIES.put("SQRT", SqrtElement::new);
        FACTORIES.put("LN", LnElement::new);
        FACTORIES.put("EXP", ExpElement::new);
        FACTORIES.put("SIN", SinElement::new);
        FACTORIES.put("COS", CosElement::new);
        FACTORIES.put("TAN", TanElement::new);
        FACTORIES.put("ASIN", AsinElement::new);
        FACTORIES.put("ACOS", AcosElement::new);
        FACTORIES.put("ATAN", AtanElement::new);
        FACTORIES.put("FRAC", FracElement::new);
        FACTORIES.put("EXPT", ExptElement::new);
        FACTORIES.put("Shr", ShrElement::new);
        FACTORIES.put("SHR", ShrElement::new);
        FACTORIES.put("MOVE", MoveElement::new);
        FACTORIES.put("S_Move", SMoveElement::new);
        FACTORIES.put("S_MOVE", SMoveElement::new);
        FACTORIES.put("Deserialize", DeserializeElement::new);
        FACTORIES.put("Serialize", SerializeElement::new);
        FACTORIES.put("MOVE_BLK", MoveBlkElement::new);
        FACTORIES.put("MOVE_BLK_VARIANT", MoveBlkVariantElement::new);
        FACTORIES.put("UMOVE_BLK", UmoveBlkElement::new);
        FACTORIES.put("FILL_BLK", FillBlkElement::new);
        FACTORIES.put("UFILL_BLK", UfillBlkElement::new);
        FACTORIES.put("SCATTER", ScatterElement::new);
        FACTORIES.put("SCATTER_BLK", ScatterBlkElement::new);
        FACTORIES.put("GATHER", GatherElement::new);
        FACTORIES.put("GATHER_BLK", GatherBlkElement::new);
        FACTORIES.put("AssignmentAttempt", AssignmentAttemptElement::new);
        FACTORIES.put("SWAP", SwapElement::new);
        FACTORIES.put("ReadFromArrayDB", ReadFromArrayDBElement::new);
        FACTORIES.put("WriteToArrayDB", WriteToArrayDBElement::new);
        FACTORIES.put("ReadFromArrayDBL", ReadFromArrayDBLElement::new);
        FACTORIES.put("WriteToArrayDBL", WriteToArrayDBLElement::new);
        FACTORIES.put("VariantGet", VariantGetElement::new);
        FACTORIES.put("VariantPut", VariantPutElement::new);
        FACTORIES.put("CountOfElements", CountOfElementsElement::new);
        FACTORIES.put("ResolveSymbols", ResolveSymbolsElement::new);
        FACTORIES.put("MoveResolvedSymbolsToBuffer", MoveResolvedSymbolsToBufferElement::new);
        FACTORIES.put("MoveResolvedSymbolsFromBuffer", MoveResolvedSymbolsFromBufferElement::new);
        FACTORIES.put("LOWER_BOUND", LowerBoundElement::new);
        FACTORIES.put("UPPER_BOUND", UpperBoundElement::new);
        FACTORIES.put("FieldRead", FieldReadElement::new);
        FACTORIES.put("FieldWrite", FieldWriteElement::new);
        FACTORIES.put("BLKMOV", BlkmovElement::new);
        FACTORIES.put("UBLKMOV", UblkmovElement::new);
        FACTORIES.put("FILL", FillElement::new);
        FACTORIES.put("CONVERT", ConvertElement::new);
        FACTORIES.put("ROUND", RoundElement::new);
        FACTORIES.put("CEIL", CeilElement::new);
        FACTORIES.put("FLOOR", FloorElement::new);
        FACTORIES.put("TRUNC", TruncElement::new);
        FACTORIES.put("Scale", ScaleXElement::new);
        FACTORIES.put("SCALE_X", ScaleXElement::new);
    }
    private ElementRegistry() { }

    public static Set<String> instructions() { return Collections.unmodifiableSet(FACTORIES.keySet()); }

    public static Element create(String instruction) {
        Supplier<Element> factory = FACTORIES.get(instruction);
        if (factory == null && instruction != null) {
            for (Map.Entry<String, Supplier<Element>> entry : FACTORIES.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(instruction.trim())) {
                    factory = entry.getValue();
                    break;
                }
            }
        }
        return factory == null ? new UnsupportedElement(instruction) : factory.get();
    }
}
