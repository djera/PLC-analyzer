package djera.control.dbstorage;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.google.gson.JsonObject;
import djera.control.dbstorage.RecordingRollups.Summary;

final class RecordedSignalReader {
    private final PostgresDatabase database;

    RecordedSignalReader(PostgresDatabase database) { this.database = database; }

    Map<String, Object> read(UUID recordingId, String address, long fromMs, long toMs, int maxPoints) throws SQLException {
        if (fromMs < 0 || toMs <= fromMs || toMs > Long.MAX_VALUE / 1_000_000L
                || maxPoints < 16 || maxPoints > 5000 || address == null || address.trim().isEmpty()) {
            throw new IllegalArgumentException("Supply memAddress, from < to in epoch milliseconds, and maxPoints between 16 and 5000");
        }
        long from = fromMs * 1_000_000L, to = toMs * 1_000_000L;
        try (Connection connection = database.openConnection()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try {
                try (Statement sql = connection.createStatement()) { sql.execute("SET LOCAL statement_timeout='5s'"); }
                long signal;
                try (PreparedStatement query = connection.prepareStatement("SELECT signal_id FROM recording_signals WHERE recording_uuid=? AND mem_address=?")) {
                    query.setObject(1, recordingId); query.setString(2, address);
                    try (ResultSet row = query.executeQuery()) {
                        if (!row.next()) throw new IllegalArgumentException("Unknown recording signal");
                        signal = row.getLong(1);
                    }
                }
                List<Map<String, Object>> raw = readRaw(connection, recordingId, signal, from, to, maxPoints + 1);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("recordingId", recordingId.toString()); result.put("memAddress", address);
                result.put("from", fromMs); result.put("to", toMs);
                result.put("maxPoints", maxPoints);
                if (raw.size() <= maxPoints) {
                    result.put("resolutionMs", 0); result.put("pending", false); result.put("points", raw);
                    connection.commit();
                    return result;
                }
                int maxBuckets = maxPoints / 4;
                long requiredMs = Math.max(1, (toMs - fromMs + maxBuckets - 2) / (maxBuckets - 1));
                long widthMs = requiredMs <= 1000 ? requiredMs : requiredMs <= 60_000 ? 60_000
                    : ((requiredMs + 899_999) / 900_000) * 900_000;
                long width = widthMs * 1_000_000L;
                long storedMs = widthMs >= 900_000 ? 900_000 : 60_000;
                Map<Long, Summary> summaries = new LinkedHashMap<>();
                boolean pending = widthMs >= 60_000 && isPending(connection, signal, from, to);
                if (!pending) {
                    if (widthMs < 60_000) {
                        summaries = RecordingRollups.aggregateRaw(connection, signal, from, to, width);
                    } else {
                        long stored = storedMs * 1_000_000L;
                        long alignedFrom = ((from + stored - 1) / stored) * stored;
                        long alignedTo = to / stored * stored;
                        // Partial edge buckets are recomputed from the exact requested range.
                        if (alignedFrom >= alignedTo) {
                            summaries = RecordingRollups.aggregateRaw(connection, signal, from, to, width);
                        } else {
                            merge(summaries, RecordingRollups.aggregateRaw(connection, signal, from, alignedFrom, width));
                            try (PreparedStatement query = connection.prepareStatement("SELECT bucket_ns, sample_count, numeric_count, numeric_sum, points::text FROM recording_sample_buckets WHERE signal_id=? AND resolution_ms=? AND bucket_ns>=? AND bucket_ns<? ORDER BY bucket_ns")) {
                                query.setFetchSize(256);
                                query.setLong(1, signal); query.setLong(2, storedMs); query.setLong(3, alignedFrom); query.setLong(4, alignedTo);
                                try (ResultSet rows = query.executeQuery()) {
                                    while (rows.next()) {
                                        long bucket = rows.getLong(1) / width * width;
                                        summaries.computeIfAbsent(bucket, key -> new Summary()).merge(RecordingRollups.readSummary(rows, 2));
                                    }
                                }
                            }
                            merge(summaries, RecordingRollups.aggregateRaw(connection, signal, alignedTo, to, width));
                        }
                    }
                }
                List<Map<String, Object>> points = new ArrayList<>();
                List<Map<String, Object>> buckets = new ArrayList<>();
                long count = 0;
                for (Map.Entry<Long, Summary> entry : summaries.entrySet()) {
                    Summary summary = entry.getValue();
                    count += summary.count;
                    Map<String, Object> bucket = new LinkedHashMap<>();
                    bucket.put("from", Math.max(fromMs, entry.getKey() / 1_000_000L));
                    bucket.put("to", Math.min(toMs, entry.getKey() / 1_000_000L + widthMs));
                    bucket.put("count", summary.count); bucket.put("numericCount", summary.numericCount);
                    bucket.put("sum", summary.numericCount == 0 ? null : summary.sum.toPlainString());
                    buckets.add(bucket);
                    for (JsonObject point : summary.points) {
                        Object value = null;
                        if (!point.get("value").isJsonNull()) {
                            value = point.get("value").getAsJsonPrimitive().isNumber()
                                ? point.get("value").getAsBigDecimal() : point.get("value").getAsString();
                        }
                        points.add(point(point.get("timestampNs").getAsLong(), value));
                    }
                }
                points.sort((a, b) -> Long.compare(Long.parseLong((String) a.get("timestampNs")), Long.parseLong((String) b.get("timestampNs"))));
                if (points.size() > maxPoints) throw new SQLException("Recording point budget exceeded");
                buckets.sort((a, b) -> Long.compare(((Number) a.get("from")).longValue(), ((Number) b.get("from")).longValue()));
                result.put("resolutionMs", widthMs); result.put("pending", pending);
                result.put("sampleCount", count); result.put("points", points); result.put("buckets", buckets);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    private static void merge(Map<Long, Summary> target, Map<Long, Summary> source) {
        source.forEach((bucket, summary) -> target.computeIfAbsent(bucket, key -> new Summary()).merge(summary));
    }

    private static boolean isPending(Connection connection, long signal, long from, long to) throws SQLException {
        String sql = "SELECT NOT COALESCE((SELECT complete FROM recording_rollup_progress WHERE signal_id=?),false) "
            + "OR EXISTS(SELECT 1 FROM recording_rollup_dirty WHERE signal_id=? AND bucket_ns>=? AND bucket_ns<?)";
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setLong(1, signal); query.setLong(2, signal);
            query.setLong(3, from / RecordingRollups.MINUTE_NS * RecordingRollups.MINUTE_NS); query.setLong(4, to);
            try (ResultSet row = query.executeQuery()) { row.next(); return row.getBoolean(1); }
        }
    }

    private static List<Map<String, Object>> readRaw(Connection connection, UUID recording, long signal, long from, long to, int limit) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement("SELECT timestamp_ns, integer_value, real_value, text_value FROM samples WHERE recording_uuid=? AND signal_id=? AND timestamp_ns>=? AND timestamp_ns<? ORDER BY timestamp_ns, producer_uuid, sample_seq LIMIT ?")) {
            query.setObject(1, recording); query.setLong(2, signal); query.setLong(3, from); query.setLong(4, to); query.setInt(5, limit);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    Object value = rows.getBigDecimal(2);
                    if (value == null) value = rows.getObject(3);
                    if (value == null) value = rows.getString(4);
                    if (value instanceof Double && !Double.isFinite((Double) value)) value = value.toString();
                    result.add(point(rows.getLong(1), value));
                }
            }
        }
        return result;
    }

    private static Map<String, Object> point(long timestamp, Object value) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("timestamp", timestamp / 1_000_000L);
        point.put("timestampNs", Long.toString(timestamp));
        // Preserve large integer/string precision for consumers; charts explicitly convert numeric values.
        point.put("value", value instanceof BigDecimal ? ((BigDecimal) value).toPlainString() : value);
        return point;
    }
}
