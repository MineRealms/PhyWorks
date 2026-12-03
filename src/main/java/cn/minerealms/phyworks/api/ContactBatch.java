package cn.minerealms.phyworks.api;

import java.util.List;

/**
 * Bounded contacts from one advance. Truncated means the Java point/pair budget
 * was exceeded. PhysX also has a fixed 1 MiB report stream; native overflow can
 * omit reports before the callback and is logged by PhysX, not reflected here.
 */
public record ContactBatch(List<PhysicsContact> contacts, boolean truncated) {
    public static final int MAX_POINTS = 256;
    public static final ContactBatch EMPTY = new ContactBatch(List.of(), false);

    public ContactBatch {
        contacts = List.copyOf(contacts);
        if (contacts.size() > MAX_POINTS) throw new IllegalArgumentException("Contact report budget exceeded");
    }
}
