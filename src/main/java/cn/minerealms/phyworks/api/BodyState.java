package cn.minerealms.phyworks.api;

public record BodyState(Vector3 position, Rotation rotation, Vector3 velocity, boolean sleeping,Vector3 angularVelocity) {
    public BodyState(Vector3 position,Rotation rotation,Vector3 velocity,boolean sleeping){this(position,rotation,velocity,sleeping,Vector3.ZERO);}
}
