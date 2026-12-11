package djera.analyzer.models;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;

public final class ProgramNode implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final String POWER_RAIL_ID = "$power";

    public String name;
    public String blockType;
    public int blockNumber;
    public long relationId;
    public Long blockRid;
    public final LinkedHashMap<String, String> parameterDirections = new LinkedHashMap<>();
    public final LinkedHashMap<String, String> parameterTypes = new LinkedHashMap<>();
    public final LinkedHashMap<String, String> interfaceSections = new LinkedHashMap<>();
    public final LinkedHashMap<String, Symbol> symbols = new LinkedHashMap<>();
    public final ArrayList<Network> networks = new ArrayList<>();

    public enum ElementKind { POWER_RAIL, CONTACT, COIL, OR, NOT, FUNCTION, CALL, UNKNOWN }
    public enum PinKind { ELEMENT, OPERAND, OPEN }

    public static final class Symbol implements Serializable {
        private static final long serialVersionUID = 1L;
        public String refId;
        public String name;
        public String scope;
        public boolean failSafe;
        public String type;
        public String typeRid;
        /** Canonical UDT definition ID from an explicit Block_UDT access RID, unsigned. */
        public Long typeDefinitionRid;
        public Integer stringMaxLength;
        public String accessKind;
        /** Definition linkage for physical I/O members; not a PLC read identity. */
        public String definitionId;
        public Long structuredIoTypeRid;
        public String structuredIoTypeName;
        public String declaredName;
        public String constantValue;
        public String bindingStatus;
        public final ArrayList<String> interfacePath = new ArrayList<>();
        public String area;
        public Integer dbNumber;
        public Long bitOffset;
        public Long byteOffset;
        public Integer bitNumber;
        public String address = "";
        public String memAddress;
        /** Packed IEC timer member: read the root once, then select timerMember from timerValues. */
        public String timerMemAddress;
        public String timerMember;
        public Integer calleeBlockNumber;
        public String calleeBlockType;
        public Long calleeBlockRid;
        public String interfaceBlockRefId;
        public String instructionLibraryId;
        public Boolean instructionNeedsInstance;
        public String runtimeValuePolicy;
        public String contextKey;
        public final LinkedHashMap<String, String> parameterTemplates = new LinkedHashMap<>();
        public final LinkedHashMap<String, LinkedHashMap<String, String>> instructionTemplates = new LinkedHashMap<>();
        public final LinkedHashMap<String, String> parameterDirections = new LinkedHashMap<>();
        public final LinkedHashMap<String, String> parameterTypes = new LinkedHashMap<>();
    }

    public static final class Network implements Serializable {
        private static final long serialVersionUID = 1L;
        public String refId;
        public InputProjection inputProjection;
        public int position;
        public String language;
        public String sclText = "";
        /** Original structured SCL syntax; operation source UIDs refer into this tree. */
        public String sclSourceJson;
        public String stlText = "";
        /** DATA_FLOW for LAD; CONTROL_FLOW requires following controlFlowEdges. */
        public String executionModel;
        public int stlNormalizationVersion;
        public int sclNormalizationVersion;
        public final ArrayList<ControlFlowEdge> controlFlowEdges = new ArrayList<>();
        public final LinkedHashMap<String, String> stlInstructionSupport = new LinkedHashMap<>();
        public final ArrayList<SclBlock> sclBlocks = new ArrayList<>();
        public String title = "";
        public final LinkedHashMap<String, String> titles = new LinkedHashMap<>();
        // Element and operand IDs are local to this network.
        public final LinkedHashMap<String, Element> elements = new LinkedHashMap<>();
        public final LinkedHashMap<String, Operand> operands = new LinkedHashMap<>();
        public final ArrayList<Wire> wires = new ArrayList<>();
        public final ArrayList<Rung> rungs = new ArrayList<>();
        public final ArrayList<String> issues = new ArrayList<>();
        public final ArrayList<String> signalNames = new ArrayList<>();
        public final ArrayList<String> executionOrder = new ArrayList<>();
    }

    public static final class SclBlock implements Serializable {
        private static final long serialVersionUID = 1L;
        public final ArrayList<SclFold> folds = new ArrayList<>();
    }

    public static final class SclFold implements Serializable {
        private static final long serialVersionUID = 1L;
        public final ArrayList<String> lines = new ArrayList<>();
    }

    public static final class Element implements Serializable {
        private static final long serialVersionUID = 1L;
        public String id;
        public String gate;
        public ElementKind kind;
        public String instruction;
        public String instructionClass;
        public boolean logicImplemented;
        public String resolutionStatus;
        public String unresolvedReason;
        public boolean effectsUnknown;
        public IoEffect ioEffect;
        public StructuredAccess structuredAccess;
        /** By-reference SCL actuals, keyed by formal parameter name. */
        public LinkedHashMap<String, StructuredAccess> parameterAccesses;
        public BlockCopyEffect blockCopyEffect;
        public IndirectMemoryEffect indirectMemoryEffect;
        public ClockEffect clockEffect;
        public TimerEffect timerEffect;
        public final ArrayList<CallBinding> callBindings = new ArrayList<>();
        public final ArrayList<MemoryAccess> resolvedMemoryAccesses = new ArrayList<>();
        public Condition executionCondition;
        public final LinkedHashMap<String, String> semantics = new LinkedHashMap<>();
        public final ArrayList<SourceStatement> sourceStatements = new ArrayList<>();
        public String equation = "";
        public boolean equationValid;
        public boolean disableENO;
        public String calleeSymbolRefId;
        public String interfaceSymbolRefId;
        public String instanceSymbolRefId;
        public Integer instanceDbNumber;
        public String instanceName;
        public String timerMemAddress;
        public Long calleeBlockRid;
        public Long calleeRelationId;
        public Integer calleeBlockNumber;
        public String calleeBlockType;
        public boolean calleeResolved;
        public final LinkedHashMap<String, String> pinTypes = new LinkedHashMap<>();
        public final ArrayList<String> powerInputs = new ArrayList<>();
        public final ArrayList<String> powerOutputs = new ArrayList<>();
        public final LinkedHashMap<String, String> pinAliases = new LinkedHashMap<>();
        public final LinkedHashMap<String, String> pinDirections = new LinkedHashMap<>();
        public final ArrayList<String> negatedPins = new ArrayList<>();
        public final LinkedHashMap<String, String> templateValues = new LinkedHashMap<>();
        public final LinkedHashMap<String, String> operandRefs = new LinkedHashMap<>();
        public final ArrayList<Connection> incoming = new ArrayList<>();
        public final ArrayList<Connection> outgoing = new ArrayList<>();
    }

    public static final class ClockEffect implements Serializable {
        private static final long serialVersionUID = 1L;
        public String direction;
        public String resource = "CPU_SYSTEM_TIME_UTC";
        public String dataSymbolRefId;
        public String statusSymbolRefId;
        public ValueCondition effectCondition;
    }

    public static final class TimerEffect implements Serializable {
        private static final long serialVersionUID = 1L;
        public String operation;
        public String instanceSymbolRefId;
        public String inputSymbolRefId;
        public String presetSymbolRefId;
        public final ArrayList<String> qMemberRefs = new ArrayList<>();
        public final ArrayList<String> elapsedMemberRefs = new ArrayList<>();
    }

    public static final class IndirectMemoryEffect implements Serializable {
        private static final long serialVersionUID = 1L;
        public String direction;
        public String areaSymbolRefId;
        public String dbNumberSymbolRefId;
        public String byteOffsetSymbolRefId;
        public String bitOffsetSymbolRefId;
        public String valueSymbolRefId;
        public String resultSymbolRefId;
        public String enoSymbolRefId;
        public String dataType;
        public int widthBits;
        public long byteOffsetMask = 0xffffL;
        public boolean requiresStandardDb = true;
        public ValueCondition effectCondition;
    }

    public static final class BlockCopyEffect implements Serializable {
        private static final long serialVersionUID = 1L;
        public String sourceSymbolRefId;
        public String destinationSymbolRefId;
        public String countSymbolRefId;
        public String sourceIndexSymbolRefId;
        public String destinationIndexSymbolRefId;
        public String statusSymbolRefId;
        public boolean zeroBasedIndices = true;
        public ValueCondition writeCondition;
        public String failureBehavior;
    }

    public static final class StructuredAccess implements Serializable {
        private static final long serialVersionUID = 1L;
        public String rootSymbolRefId;
        public String direction;
        public final ArrayList<AccessSelector> selectors = new ArrayList<>();
    }

    public static final class AccessSelector implements Serializable {
        private static final long serialVersionUID = 1L;
        public String kind;
        public String name;
        public String symbolRef;
        public String type;
    }

    public static final class InputProjection implements Serializable {
        private static final long serialVersionUID = 1L;
        public String parameter;
        public long callerProgramRelationId;
        public String callerBlockType;
        public int callerBlockNumber;
        public String callerNetworkRefId;
        public int callerNetworkPosition;
        public String callerElementId;
    }

    public static final class IoEffect implements Serializable {
        private static final long serialVersionUID = 1L;
        public String operation;
        public String addressSymbolRefId;
        public String recordSymbolRefId;
        public String statusSymbolRefId;
        public String recordDirection;
        public String runtimeValuePolicy = "CPU_CAPTURE_ONLY";
        public String failureBehavior;
        /** Transfer success, not a guard on invocation or on writing RET_VAL. */
        public ValueCondition successCondition;
        public final ArrayList<String> recordMemberRefs = new ArrayList<>();
        public final ArrayList<String> unknownRegisterRefs = new ArrayList<>();
    }

    public static final class ValueCondition implements Serializable {
        private static final long serialVersionUID = 1L;
        public String symbolRef;
        public String operator;
        public String value;
    }

    public static final class MemoryAccess implements Serializable {
        private static final long serialVersionUID = 1L;
        public String id;
        public String elementId;
        public String direction;
        public int executionStep;
        public int dbNumber;
        public long byteOffset;
        public int widthBits;
        public String address;
        public String sourceAccessId;
        public Integer sourceDbNumber;
        public Long sourceByteOffset;
        public Integer sourceWidthBits;
        public Integer valueBitOffset;
        public Long constantValue;
        public String bindingStatus;
        public final ArrayList<String> memberRefs = new ArrayList<>();
        public final ArrayList<String> sourceMemberRefs = new ArrayList<>();
    }

    public static final class CallBinding implements Serializable {
        private static final long serialVersionUID = 1L;
        public String formalName;
        public String formalNumber;
        public String actualSymbolRefId;
        public String declaredType;
        public String actualType;
        public String direction;
        public String sourceId;
        public String expressionJson;
        public String resolutionStatus;
    }

    public static final class Condition implements Serializable {
        private static final long serialVersionUID = 1L;
        public String symbolRef;
        public boolean requiredValue;
    }

    public static final class ControlFlowEdge implements Serializable {
        private static final long serialVersionUID = 1L;
        public String fromElementId;
        public String toElementId;
        public Condition condition;
        public boolean uncertain;
    }

    public static final class SourceStatement implements Serializable {
        private static final long serialVersionUID = 1L;
        public String id;
        public int position;
        public String opcode;
        public String operandRef;
        public String labelRef;
        public String text;
        public long blockRelationId;
        public int blockNumber;
        public String networkRefId;
        public int networkPosition;
        public ArrayList<String> regionIds;
    }

    public static final class Operand implements Serializable {
        private static final long serialVersionUID = 1L;
        public String id;
        public String symbolRefId;
    }

    public static final class Pin implements Serializable {
        private static final long serialVersionUID = 1L;
        public PinKind kind;
        public String nodeId;
        public String name;
    }

    public static final class Wire implements Serializable {
        private static final long serialVersionUID = 1L;
        public String id;
        public boolean powerRail;
        public final ArrayList<Pin> pins = new ArrayList<>();
    }

    public static final class Connection implements Serializable {
        private static final long serialVersionUID = 1L;
        public String wireId;
        public String fromElementId;
        public String fromPin;
        public String toElementId;
        public String toPin;

        public Connection(String wireId, String fromElementId, String fromPin,
                          String toElementId, String toPin) {
            this.wireId = wireId;
            this.fromElementId = fromElementId;
            this.fromPin = fromPin;
            this.toElementId = toElementId;
            this.toPin = toPin;
        }
    }

    public static final class Rung implements Serializable {
        private static final long serialVersionUID = 1L;
        public final ArrayList<String> entryElementIds = new ArrayList<>();
        public final ArrayList<String> elementIds = new ArrayList<>();
        public final ArrayList<String> wireIds = new ArrayList<>();
    }
}
