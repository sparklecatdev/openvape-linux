package gg.vape.module.utility.pearlcatch;

public final class CollisionStep {
    public final PearlCatchVector position;
    public final boolean collided;
    public CollisionStep(PearlCatchVector position, boolean collided) { this.position = position; this.collided = collided; }
}
