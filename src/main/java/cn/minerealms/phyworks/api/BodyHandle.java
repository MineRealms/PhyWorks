package cn.minerealms.phyworks.api;

import java.util.UUID;

/** Opaque identity; never contains a native pointer and is never reused. */
public record BodyHandle(UUID world, long sequence) { }
