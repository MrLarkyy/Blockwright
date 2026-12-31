package dev.blockwright.serverrunner

/**
 * A minimal Velocity plugin: the integration test packs this class into a jar with a `velocity-plugin.json`. Velocity
 * creates it through its public no-argument constructor, so it needs no Velocity API, and it must stay free of other
 * classes because only this one goes into the jar.
 */
class ProbeProxyPlugin {
    init {
        System.out.println("blockwright-probe-loaded")
    }
}
