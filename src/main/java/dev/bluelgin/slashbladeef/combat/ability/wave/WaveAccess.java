package dev.bluelgin.slashbladeef.combat.ability.wave;

/** Internal native-entity adoption marker; intentionally not a public ABI. */
public interface WaveAccess {
    boolean esb$isManagedWave();
    WaveState esb$waveState();
    void esb$prepareMotion();
    WaveTickTrace esb$tickTrace();
    WaveMeshSweep.Prepared esb$preparedMesh(WaveGeometry.Shape shape,WaveGeometry.Frame frame);
    java.util.List<WaveClashMath.Facet> esb$clashFacets(WaveGeometry.Shape shape,WaveGeometry.Frame frame);
    void esb$recordWall(WaveCollision.WallContact wall);
    void esb$nativeWallAttempted();
    void esb$nativeEntityCanceled(net.minecraft.world.entity.Entity entity);
}
