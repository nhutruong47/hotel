'use client';

import { useRef, Suspense } from 'react';
import { Canvas, useFrame } from '@react-three/fiber';
import { Float, OrbitControls, Sparkles, ContactShadows, MeshReflectorMaterial } from '@react-three/drei';
import type * as THREE from 'three';

function ArchitecturalVillaModel() {
  const groupRef = useRef<THREE.Group>(null);
  const ringRef = useRef<THREE.Mesh>(null);
  const outerRingRef = useRef<THREE.Mesh>(null);

  useFrame((state, delta) => {
    const t = state.clock.getElapsedTime();
    if (groupRef.current) {
      groupRef.current.rotation.y += delta * 0.16;
      groupRef.current.position.y = Math.sin(t * 0.8) * 0.08;
    }
    if (ringRef.current) {
      ringRef.current.rotation.z = t * 0.25;
      ringRef.current.rotation.x = Math.PI / 2.4 + Math.sin(t * 0.5) * 0.08;
    }
    if (outerRingRef.current) {
      outerRingRef.current.rotation.z = -t * 0.15;
      outerRingRef.current.rotation.y = Math.cos(t * 0.4) * 0.15;
    }
  });

  return (
    <group>
      <Float speed={1.6} rotationIntensity={0.25} floatIntensity={0.35}>
        <group ref={groupRef}>
          {/* Elevated Stone Foundation Platform */}
          <mesh position={[0, -0.55, 0]} castShadow receiveShadow>
            <boxGeometry args={[4.4, 0.26, 3.0]} />
            <meshStandardMaterial color="#e5dccb" roughness={0.45} metalness={0.12} />
          </mesh>

          {/* Emerald Infinity Pool Slab */}
          <mesh position={[0, -0.4, 1.05]}>
            <boxGeometry args={[3.9, 0.08, 0.72]} />
            <meshPhysicalMaterial
              color="#1c7c68"
              roughness={0.08}
              metalness={0.2}
              transmission={0.55}
              thickness={0.6}
              clearcoat={1}
            />
          </mesh>

          {/* Main Lower Glass Pavilion */}
          <mesh position={[-0.35, 0.15, -0.15]} castShadow>
            <boxGeometry args={[3.2, 1.12, 1.9]} />
            <meshPhysicalMaterial
              color="#9be0c8"
              roughness={0.08}
              metalness={0.15}
              transmission={0.72}
              thickness={0.4}
              ior={1.45}
              clearcoat={1}
            />
          </mesh>

          {/* Warm Interior Amber Core Glow */}
          <mesh position={[-0.35, 0.12, -0.15]}>
            <boxGeometry args={[2.5, 0.78, 1.35]} />
            <meshStandardMaterial
              color="#f6c473"
              emissive="#e8a94a"
              emissiveIntensity={0.95}
              roughness={0.35}
            />
          </mesh>

          {/* Cantilevered Upper Luxury Suite (Dark Timber & Brushed Gold) */}
          <mesh position={[0.45, 0.98, -0.1]} castShadow>
            <boxGeometry args={[3.1, 0.78, 2.05]} />
            <meshStandardMaterial color="#19342a" roughness={0.38} metalness={0.35} />
          </mesh>

          {/* Floating Architectural Roof Canopy */}
          <mesh position={[0.35, 1.44, -0.08]} castShadow>
            <boxGeometry args={[3.85, 0.1, 2.55]} />
            <meshStandardMaterial color="#c49a57" roughness={0.22} metalness={0.85} />
          </mesh>

          {/* Minimalist Brushed-Gold Structural Pillars */}
          {[
            [-1.7, 0.15, 0.65],
            [1.65, 0.15, 0.65],
            [1.65, 0.98, 0.8],
          ].map(([x, y, z], idx) => (
            <mesh key={idx} position={[x, y, z]}>
              <cylinderGeometry args={[0.04, 0.04, 1.15, 16]} />
              <meshStandardMaterial color="#d4af6a" metalness={0.9} roughness={0.2} />
            </mesh>
          ))}
        </group>
      </Float>

      {/* High-Tech Orbiting Telemetry Rings */}
      <mesh ref={ringRef} position={[0, 0.25, 0]}>
        <torusGeometry args={[3.25, 0.018, 16, 120]} />
        <meshStandardMaterial color="#d4af6a" emissive="#c49a57" emissiveIntensity={0.6} metalness={0.9} roughness={0.2} />
      </mesh>
      <mesh ref={outerRingRef} position={[0, 0.25, 0]} rotation={[Math.PI / 3, 0.3, 0]}>
        <torusGeometry args={[3.85, 0.012, 16, 120]} />
        <meshStandardMaterial color="#58b89b" emissive="#2a8a6e" emissiveIntensity={0.5} metalness={0.8} roughness={0.2} />
      </mesh>

      {/* Golden Da Lat Pine Forest Fireflies */}
      <Sparkles count={70} scale={[8, 4.5, 8]} size={2.6} speed={0.45} opacity={0.75} color="#f5d287" />

      {/* Reflective Obsidian Water Floor */}
      <mesh rotation={[-Math.PI / 2, 0, 0]} position={[0, -1.15, 0]}>
        <planeGeometry args={[28, 28]} />
        <MeshReflectorMaterial
          blur={[260, 80]}
          resolution={512}
          mixBlur={0.9}
          mixStrength={18}
          roughness={0.85}
          depthScale={0.9}
          color="#0c1a14"
          metalness={0.45}
          mirror={0.35}
        />
      </mesh>

      <ContactShadows position={[0, -1.12, 0]} opacity={0.45} scale={10} blur={2.4} far={4} />
    </group>
  );
}

/**
 * Interactive WebGL 3D Villa Pavilion Stage powered by Three.js + React Three Fiber.
 */
export function SpatialVillaCanvas() {
  return (
    <div className="relative h-[420px] w-full overflow-hidden rounded-[2.2rem] border border-white/15 bg-gradient-to-br from-[#0b1712] via-[#132920] to-[#08120e] shadow-[0_32px_100px_rgba(6,16,12,0.55)] sm:h-[520px]">
      {/* Tech HUD Overlay Header */}
      <div className="pointer-events-none absolute left-5 top-5 z-10 flex flex-wrap items-center gap-2">
        <span className="inline-flex items-center gap-2 rounded-full border border-amber-300/30 bg-black/45 px-3.5 py-1.5 font-mono text-[0.65rem] font-semibold uppercase tracking-[0.2em] text-amber-200 backdrop-blur-md">
          <span className="h-1.5 w-1.5 animate-ping rounded-full bg-amber-300" />
          REAL-TIME WEBGL 3D PAVILION
        </span>
        <span className="rounded-full border border-emerald-300/20 bg-black/35 px-3 py-1.5 font-mono text-[0.62rem] uppercase tracking-[0.16em] text-emerald-200/85 backdrop-blur-md">
          Kéo để xoay 360°
        </span>
      </div>

      {/* Bottom Tech Telemetry Overlay */}
      <div className="pointer-events-none absolute bottom-5 left-5 right-5 z-10 flex flex-wrap items-end justify-between gap-3">
        <div>
          <p className="font-mono text-[0.62rem] uppercase tracking-[0.22em] text-amber-300/80">
            NHU ARCHITECTURAL ENGINE · 60 FPS
          </p>
          <p className="mt-1 font-serif text-xl text-white sm:text-2xl">
            Kiến trúc kính vô cực giữa rừng thông Đà Lạt
          </p>
        </div>
        <div className="flex gap-2 font-mono text-[0.62rem] text-white/75">
          <span className="rounded-full border border-white/15 bg-white/10 px-3 py-1 backdrop-blur-md">SMART LOCK</span>
          <span className="rounded-full border border-white/15 bg-white/10 px-3 py-1 backdrop-blur-md">DRONE SURVEY</span>
          <span className="rounded-full border border-white/15 bg-white/10 px-3 py-1 backdrop-blur-md">AI CONCIERGE</span>
        </div>
      </div>

      <Canvas
        shadows
        dpr={[1, 1.75]}
        camera={{ position: [4.8, 2.7, 5.8], fov: 38 }}
        gl={{ antialias: true, powerPreference: 'high-performance' }}
      >
        <color attach="background" args={['#0b1712']} />
        <fog attach="fog" args={['#0b1712', 9, 22]} />
        <ambientLight intensity={0.45} />
        <directionalLight position={[6, 8, 5]} intensity={1.8} color="#fff2d6" castShadow />
        <pointLight position={[-4, 3, -3]} intensity={1.4} color="#34d399" />
        <pointLight position={[3, 1.5, 4]} intensity={1.1} color="#f5c16c" />

        <Suspense fallback={null}>
          <ArchitecturalVillaModel />
        </Suspense>

        <OrbitControls
          enableZoom={false}
          enablePan={false}
          maxPolarAngle={Math.PI / 2.15}
          minPolarAngle={Math.PI / 4}
          autoRotate={false}
        />
      </Canvas>
    </div>
  );
}
