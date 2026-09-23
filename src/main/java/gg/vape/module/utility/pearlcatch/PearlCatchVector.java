package gg.vape.module.utility.pearlcatch;

public final class PearlCatchVector {
    public final double x;
    public final double y;
    public final double z;

    public PearlCatchVector(double x, double y, double z) {
        this.x = x; this.y = y; this.z = z;
    }

    public PearlCatchVector add(PearlCatchVector other) { return add(other.x, other.y, other.z); }
    public PearlCatchVector add(double x, double y, double z) { return new PearlCatchVector(this.x + x, this.y + y, this.z + z); }
    public PearlCatchVector subtract(PearlCatchVector other) { return new PearlCatchVector(this.x - other.x, this.y - other.y, this.z - other.z); }
    public PearlCatchVector scale(double factor) { return new PearlCatchVector(this.x * factor, this.y * factor, this.z * factor); }
    public PearlCatchVector normalize() { double length = Math.sqrt(dot(this)); return length < 1.0E-9 ? null : scale(1.0 / length); }
    public double dot(PearlCatchVector other) { return this.x * other.x + this.y * other.y + this.z * other.z; }
    public double distanceSquared(PearlCatchVector other) { double x = this.x - other.x; double y = this.y - other.y; double z = this.z - other.z; return x * x + y * y + z * z; }
    public static double getX(PearlCatchVector vector) { return vector.x; }
    public static double getY(PearlCatchVector vector) { return vector.y; }
    public static double getZ(PearlCatchVector vector) { return vector.z; }
    public static PearlCatchVector add(PearlCatchVector a, PearlCatchVector b) { return a.add(b); }
    public static PearlCatchVector add(PearlCatchVector a, double x, double y, double z) { return a.add(x, y, z); }
    public static PearlCatchVector subtract(PearlCatchVector a, PearlCatchVector b) { return a.subtract(b); }
    public static PearlCatchVector scale(PearlCatchVector a, double factor) { return a.scale(factor); }
    public static PearlCatchVector normalize(PearlCatchVector a) { return a.normalize(); }
    public static double dot(PearlCatchVector a, PearlCatchVector b) { return a.dot(b); }
    public static double distanceSquared(PearlCatchVector a, PearlCatchVector b) { return a.distanceSquared(b); }
}
