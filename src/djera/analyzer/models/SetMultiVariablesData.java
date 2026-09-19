package djera.analyzer.models;

import djera.analyzer.models.S7CommPlusPacket.ItemAddress;
import djera.analyzer.models.S7CommPlusPacket.S7Value;

/** Addresses and their corresponding write values, paired by array index. */
public final class SetMultiVariablesData {
    public final ItemAddress[] addresses;
    public final S7Value[] values;

    public S7CommPlusRequests.SetMultiVariablesRequest getRequestObject(
            S7CommPlusRequests.ObjectQualifier qualifier, long integrityId) {
        return new S7CommPlusRequests.SetMultiVariablesRequest(this, qualifier, integrityId);
    }

    public SetMultiVariablesData(ItemAddress[] addresses, S7Value[] values) {
        if (addresses == null || values == null || addresses.length != values.length)
            throw new IllegalArgumentException("address/value count mismatch");
        for (int i = 0; i < addresses.length; i++) {
            if (addresses[i] == null || values[i] == null)
                throw new IllegalArgumentException("Missing address/value at index " + i);
        }
        this.addresses = addresses.clone();
        this.values = values.clone();
    }
}
