package djera.session.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import djera.analyzer.models.DBValue;
import djera.analyzer.models.DataBlock;

/** Versioned, length-prefixed encoding of definitions only, in declaration order. */
final class SessionSchemaHash {
    private SessionSchemaHash() { }

    static String calculateObserving(List<DBValue> values) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            text(out, "iba-observing-v2");
            members(out, values, true, false);
            out.flush();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
            StringBuilder hash = new StringBuilder(64);
            for (byte b : digest) {
                hash.append(Character.forDigit((b & 255) >>> 4, 16));
                hash.append(Character.forDigit(b & 15, 16));
            }
            return hash.toString();
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot calculate observing list hash", e);
        }
    }

    static String calculate(List<DataBlock> blocks) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            DataOutputStream out = new DataOutputStream(new DigestOutputStream(new OutputStream() {
                public void write(int value) { }
                public void write(byte[] bytes, int offset, int length) { }
            }, digest));
            text(out, "iba-schema-v9");
            out.writeInt(blocks == null ? -1 : blocks.size());
            if (blocks != null) for (DataBlock block : blocks) {
                out.writeBoolean(block != null);
                if (block == null) continue;
                out.writeInt(block.dbNumber);
                text(out, block.name);
                out.writeBoolean(block.systemDb);
                out.writeByte(block.optimized == null ? -1 : block.optimized ? 1 : 0);
                out.writeLong(block.relationId);
                members(out, block.values, true, true);
            }
            out.flush();
            StringBuilder hash = new StringBuilder(64);
            for (byte b : digest.digest()) {
                hash.append(Character.forDigit((b & 255) >>> 4, 16));
                hash.append(Character.forDigit(b & 15, 16));
            }
            return hash.toString();
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot calculate session schema hash", e);
        }
    }

    private static void members(DataOutputStream out, List<DBValue> values, boolean countChildren, boolean includeSchemaMetadata) throws IOException {
        out.writeInt(values == null ? -1 : values.size());
        if (values == null) return;
        for (DBValue value : values) {
            out.writeBoolean(value != null);
            if (value == null) continue;
            text(out, value.name);
            text(out, value.structName);
            if (includeSchemaMetadata) {
                text(out, value.definitionId);
                text(out, value.parentDefinitionId);
                text(out, value.definitionStatus);
                text(out, value.definitionIssue);
                text(out, value.definitionSource);
                out.writeBoolean(value.typeDefinitionRid != null);
                if (value.typeDefinitionRid != null) out.writeLong(value.typeDefinitionRid);
                out.writeByte(value.retained == null ? -1 : value.retained ? 1 : 0);
                Map<String, String> comments = value.comments == null ? new TreeMap<>() : new TreeMap<>(value.comments);
                out.writeInt(comments.size());
                for (Map.Entry<String, String> comment : comments.entrySet()) {
                    text(out, comment.getKey());
                    text(out, comment.getValue());
                }
            }
            text(out, value.type == null ? null : value.type.name());
            if (includeSchemaMetadata && value.type == DBValue.DBValueType.STRING)
                out.writeInt(value.stringMaxLength == null ? -1 : value.stringMaxLength);
            text(out, value.rid);
            text(out, value.offset);
            text(out, value.stdO);
            text(out, value.reportedOffset);
            out.writeLong(value.relationId);
            out.writeBoolean(value.readable);
            out.writeInt(value.lid == null ? -1 : value.lid.length);
            if (value.lid != null) for (long lid : value.lid) out.writeLong(lid);
            if (countChildren) members(out, value.children, countChildren, includeSchemaMetadata);
        }
    }

    private static void text(DataOutputStream out, String text) throws IOException {
        if (text == null) { out.writeInt(-1); return; }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }
}
