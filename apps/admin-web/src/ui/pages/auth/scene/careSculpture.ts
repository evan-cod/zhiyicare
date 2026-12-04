import * as THREE from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import { createAnatomicalHeart } from './anatomicalHeart'

export interface CareSculpture {
  resize: (width: number, height: number) => void
  setMotion: (enabled: boolean) => void
  setPointer: (x: number, y: number) => void
  dispose: (releaseContext?: boolean) => void
}

/** Original real-time medical composition: optical glass heart, helix and a traveling pulse. */
export function createCareSculpture(canvas: HTMLCanvasElement): CareSculpture {
  const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true, powerPreference: 'low-power' })
  const scene = new THREE.Scene()
  const resources: { dispose: () => void }[] = []
  const own = <T extends { dispose: () => void }>(value: T): T => {
    resources.push(value)
    return value
  }
  let disposed = false
  const dispose = (releaseContext = true) => {
    if (disposed) return
    disposed = true
    renderer.setAnimationLoop(null)
    resources.forEach((resource) => resource.dispose())
    scene.clear()
    renderer.dispose()
    if (releaseContext) renderer.forceContextLoss()
  }

  try {
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.6))
    renderer.setClearColor(0xc2dcf4, 0)
    renderer.outputColorSpace = THREE.SRGBColorSpace
    renderer.toneMapping = THREE.ACESFilmicToneMapping
    renderer.toneMappingExposure = 0.86
    renderer.transmissionResolutionScale = 0.8

    const camera = new THREE.PerspectiveCamera(32, 1, 0.1, 40)
    camera.position.set(0, 0.2, 11)
    camera.lookAt(0, 0.1, 0)
    const sculpture = new THREE.Group()
    scene.add(sculpture)
    const pmrem = new THREE.PMREMGenerator(renderer)
    const studio = new RoomEnvironment()
    // Long softboxes create continuous glass highlights instead of little white squares.
    studio.traverse((object) => {
      if (!(object instanceof THREE.Mesh) || !(object.material instanceof THREE.MeshLambertMaterial)) return
      object.material.emissiveIntensity *= 0.32
      if (object.scale.z < 0.2) {
        object.scale.x *= 0.22
        object.scale.y *= 2.6
      } else if (object.scale.x < 0.2) {
        object.scale.y *= 2.2
        object.scale.z *= 0.45
      }
    })
    try {
      const environment = own(pmrem.fromScene(studio, 0.025, 0.1, 100))
      scene.environment = environment.texture
    } finally {
      studio.dispose()
      pmrem.dispose()
    }
    scene.environmentIntensity = 0.8
    scene.add(new THREE.HemisphereLight(0xf2f9ff, 0x5885bd, 0.65))
    const key = new THREE.DirectionalLight(0xffffff, 1.5)
    key.position.set(-3, 5, 5)
    scene.add(key)
    const rim = new THREE.DirectionalLight(0x6297ff, 2)
    rim.position.set(4, 1, -3)
    scene.add(rim)
    const fill = new THREE.DirectionalLight(0xb498ff, 1.2)
    fill.position.set(-4, -1, 2)
    scene.add(fill)

    const glass = (color: number, thickness = 0.45, transmission = 0.9) =>
      own(
        new THREE.MeshPhysicalMaterial({
          color,
          roughness: 0.08,
          metalness: 0,
          transmission,
          thickness,
          ior: 1.46,
          dispersion: 0.65,
          clearcoat: 1,
          clearcoatRoughness: 0.04,
          iridescence: 0.12,
          iridescenceIOR: 1.3,
          iridescenceThicknessMinimum: 120,
          iridescenceThicknessMaximum: 420,
          attenuationColor: new THREE.Color(color),
          attenuationDistance: 3.5,
          envMapIntensity: 0.9
        })
      )
    const normalSize = 128
    const normalData = new Uint8Array(normalSize * normalSize * 4)
    const relief = (u: number, v: number) =>
      Math.sin(u * Math.PI * 12 + Math.cos(v * Math.PI * 10) * 0.8) * 0.5 +
      Math.sin(u * Math.PI * 26 - v * Math.PI * 18) * 0.2 +
      Math.cos(u * Math.PI * 40 + Math.sin(v * Math.PI * 24)) * 0.08
    for (let y = 0; y < normalSize; y++) {
      for (let x = 0; x < normalSize; x++) {
        const u = x / normalSize
        const v = y / normalSize
        const delta = 1 / normalSize
        const dx = relief(u + delta, v) - relief(u - delta, v)
        const dy = relief(u, v + delta) - relief(u, v - delta)
        const normal = new THREE.Vector3(-dx, -dy, 1).normalize()
        const offset = (y * normalSize + x) * 4
        normalData[offset] = (normal.x * 0.5 + 0.5) * 255
        normalData[offset + 1] = (normal.y * 0.5 + 0.5) * 255
        normalData[offset + 2] = (normal.z * 0.5 + 0.5) * 255
        normalData[offset + 3] = 255
      }
    }
    const microSurface = own(new THREE.DataTexture(normalData, normalSize, normalSize))
    microSurface.wrapS = microSurface.wrapT = THREE.RepeatWrapping
    microSurface.magFilter = microSurface.minFilter = THREE.LinearFilter
    microSurface.needsUpdate = true
    const heartGlass = glass(0xb8d3f2, 0.85, 1)
    heartGlass.normalMap = microSurface
    heartGlass.normalScale.setScalar(0.12)
    const vesselGlass = glass(0xb4cff1, 0.65, 1)
    const veinMaterial = own(
      new THREE.MeshPhysicalMaterial({
        color: 0x91b8e6,
        roughness: 0.17,
        metalness: 0.08,
        transmission: 0.72,
        thickness: 0.08
      })
    )
    const heart = createAnatomicalHeart({ glass: heartGlass, vesselGlass, veinMaterial, own })
    heart.position.set(0.6, -0.05, 0.3)
    heart.rotation.set(0.02, -0.06, -0.13)
    heart.scale.setScalar(1.64)
    sculpture.add(heart)

    const helix = new THREE.Group()
    const helixGlass = glass(0x9db9ed, 0.56, 1)
    helixGlass.normalMap = microSurface
    helixGlass.normalScale.setScalar(0.07)
    const pairMaterials = [glass(0xb4d2f6, 0.19, 1), glass(0xbdc8f4, 0.19, 1)]
    const helixHeight = 5.1
    const turns = 1.65
    const radius = 0.55
    const pointOnHelix = (t: number, phase = 0) => {
      const a = t * Math.PI * 2 * turns + phase
      return new THREE.Vector3(Math.cos(a) * radius, (t - 0.5) * helixHeight, Math.sin(a) * radius)
    }
    const jointGeometry = own(new THREE.SphereGeometry(0.137, 24, 18))
    for (const phase of [0, Math.PI]) {
      const points = Array.from({ length: 321 }, (_, i) => pointOnHelix(i / 320, phase))
      const curve = new THREE.CatmullRomCurve3(points)
      const backbone = own(new THREE.TubeGeometry(curve, 320, 0.14, 20, false))
      const vertices = backbone.getAttribute('position')
      // A barely perceptible contour gives the continuous glass backbone soft organic reflections.
      for (let i = 0; i <= 320; i++) {
        const center = curve.getPointAt(i / 320)
        const swell = 1 + Math.sin((i / 320) * Math.PI * 52) * 0.045 + Math.sin(i * 0.13) * 0.02
        for (let j = 0; j <= 20; j++) {
          const index = i * 21 + j
          const point = new THREE.Vector3().fromBufferAttribute(vertices, index)
          point.sub(center).multiplyScalar(swell).add(center)
          vertices.setXYZ(index, point.x, point.y, point.z)
        }
      }
      backbone.computeVertexNormals()
      helix.add(new THREE.Mesh(backbone, helixGlass))
      for (const t of [0, 1]) {
        const end = new THREE.Mesh(jointGeometry, helixGlass)
        end.position.copy(pointOnHelix(t, phase))
        end.scale.setScalar(1.02)
        helix.add(end)
      }
    }
    const pairCount = 26
    const rungGeometry = own(new THREE.CylinderGeometry(0.047, 0.047, 1, 16, 28))
    const rungVertices = rungGeometry.getAttribute('position')
    for (let i = 0; i < rungVertices.count; i++) {
      const y = rungVertices.getY(i)
      const swell = 1 + Math.cos(y * Math.PI * 9) * 0.07
      rungVertices.setXYZ(i, rungVertices.getX(i) * swell, y, rungVertices.getZ(i) * swell)
    }
    rungGeometry.computeVertexNormals()
    const halves = pairMaterials.map((material) => new THREE.InstancedMesh(rungGeometry, material, pairCount))
    const transform = new THREE.Object3D()
    const vertical = new THREE.Vector3(0, 1, 0)
    for (let i = 0; i < pairCount; i++) {
      const t = (i + 0.6) / (pairCount + 0.2)
      const start = pointOnHelix(t)
      const end = pointOnHelix(t, Math.PI)
      const center = start.clone().add(end).multiplyScalar(0.5)
      const direction = end.clone().sub(start).normalize()
      for (const side of [0, 1]) {
        transform.position.copy(side === 0 ? start : end).lerp(center, 0.5)
        transform.quaternion.setFromUnitVectors(vertical, direction)
        transform.scale.set(1, radius - 0.025, 1)
        transform.updateMatrix()
        halves[(i + side) % 2]!.setMatrixAt(i, transform.matrix)
      }
    }
    for (const mesh of halves) {
      own(mesh)
      mesh.instanceMatrix.needsUpdate = true
      helix.add(mesh)
    }
    helix.position.set(-2.65, 0.1, -0.3)
    helix.rotation.set(0.04, 0.1, -0.4)
    sculpture.add(helix)

    // Rounded foreground pulse, spatially in front of the heart rather than a flat label.
    const pulsePoints = [
      [-3.8, -0.9, 1.95],
      [-1.15, -0.9, 1.95],
      [-0.88, -0.9, 1.95],
      [-0.7, -0.64, 1.95],
      [-0.4, -1.23, 1.95],
      [-0.02, 0.42, 1.95],
      [0.38, -1.72, 1.95],
      [0.68, -0.72, 1.95],
      [0.86, -0.9, 1.95],
      [3.45, -0.9, 1.95]
    ].map(([x = 0, y = 0, z = 0]) => new THREE.Vector3(x, y, z))
    const pulsePath = new THREE.CurvePath<THREE.Vector3>()
    for (let i = 1; i < pulsePoints.length; i++)
      pulsePath.add(new THREE.LineCurve3(pulsePoints[i - 1]!, pulsePoints[i]!))
    const pulseMat = own(
      new THREE.MeshBasicMaterial({ color: 0xd8ffff, transparent: true, depthWrite: false, toneMapped: false })
    )
    const pulseGlowMat = own(
      new THREE.MeshBasicMaterial({
        color: 0x40d7ff,
        transparent: true,
        opacity: 0.24,
        depthWrite: false,
        toneMapped: false
      })
    )
    const pulse = new THREE.Group()
    pulse.add(new THREE.Mesh(own(new THREE.TubeGeometry(pulsePath, 240, 0.024, 8, false)), pulseMat))
    pulse.add(new THREE.Mesh(own(new THREE.TubeGeometry(pulsePath, 240, 0.065, 8, false)), pulseGlowMat))
    const pulseTip = new THREE.Mesh(
      own(new THREE.SphereGeometry(0.052, 20, 16)),
      own(new THREE.MeshBasicMaterial({ color: 0xffffff, transparent: true, depthWrite: false, toneMapped: false }))
    )
    pulse.add(pulseTip)
    sculpture.add(pulse)

    // One small frosted capsule balances the right side, with the same studio light.
    const capsule = new THREE.Group()
    const capGeo = own(new THREE.SphereGeometry(0.27, 32, 24, 0, Math.PI * 2, 0, Math.PI / 2))
    const shellGeo = own(new THREE.CylinderGeometry(0.27, 0.27, 0.4, 32, 1, true))
    const porcelain = own(
      new THREE.MeshPhysicalMaterial({ color: 0xf0f7ff, roughness: 0.17, metalness: 0.06, clearcoat: 1 })
    )
    for (const side of [-1, 1]) {
      const part = new THREE.Group()
      const mat = side === 1 ? vesselGlass : porcelain
      const shell = new THREE.Mesh(shellGeo, mat)
      shell.position.y = 0.2
      part.add(shell)
      const cap = new THREE.Mesh(capGeo, mat)
      cap.position.y = 0.4
      part.add(cap)
      part.rotation.z = side === 1 ? 0 : Math.PI
      capsule.add(part)
    }
    capsule.scale.setScalar(1.12)
    capsule.rotation.set(0.15, -0.2, 0.55)
    capsule.position.set(3.15, 2.2, 0.35)
    sculpture.add(capsule)

    const textureCanvas = document.createElement('canvas')
    textureCanvas.width = textureCanvas.height = 128
    const ctx = textureCanvas.getContext('2d')!
    const gradient = ctx.createRadialGradient(64, 64, 0, 64, 64, 64)
    gradient.addColorStop(0, 'rgba(47, 82, 144, .24)')
    gradient.addColorStop(0.4, 'rgba(67, 122, 190, .12)')
    gradient.addColorStop(1, 'rgba(67, 122, 190, 0)')
    ctx.fillStyle = gradient
    ctx.fillRect(0, 0, 128, 128)
    const shadow = new THREE.Mesh(
      own(new THREE.PlaneGeometry(4.5, 0.7)),
      own(
        new THREE.MeshBasicMaterial({
          map: own(new THREE.CanvasTexture(textureCanvas)),
          transparent: true,
          depthWrite: false
        })
      )
    )
    shadow.position.set(0.4, -2.75, -0.5)
    scene.add(shadow)

    const pointer = new THREE.Vector2()
    const smoothed = new THREE.Vector2()
    let elapsed = 0
    let lastTime = 0
    let moving = false
    function draw() {
      if (disposed) return
      sculpture.rotation.set(smoothed.y * 0.06, smoothed.x * 0.13, 0)
      heart.rotation.y = -0.06 + Math.sin(elapsed * 0.22) * 0.065
      const beatPhase = (elapsed * 0.82) % 1
      const beat =
        Math.exp(-Math.pow((beatPhase - 0.18) / 0.075, 2)) + 0.42 * Math.exp(-Math.pow((beatPhase - 0.36) / 0.085, 2))
      heart.scale.set(1.64 * (1 + beat * 0.018), 1.64 * (1 - beat * 0.009), 1.64 * (1 + beat * 0.025))
      heart.position.y = -0.05 + Math.sin(elapsed * 0.6) * 0.035
      helix.rotation.y = 0.1 + Math.sin(elapsed * 0.16) * 0.35
      capsule.position.y = 2.2 + Math.sin(elapsed * 0.5 + 0.8) * 0.07
      pulseTip.position.copy(pulsePath.getPoint((elapsed * 0.13) % 1))
      pulseGlowMat.opacity = 0.2 + beat * 0.08
      renderer.render(scene, camera)
    }
    function animate(time: number) {
      if (lastTime) elapsed += Math.max(0, Math.min((time - lastTime) / 1000, 0.05))
      lastTime = time
      smoothed.lerp(pointer, 0.04)
      draw()
    }
    return {
      resize(width, height) {
        if (!width || !height || disposed) return
        renderer.setSize(width, height, false)
        camera.aspect = width / height
        // Fit the wider composition to its actual canvas, keeping all edges clear.
        const halfViewHeight = Math.max(3.35, 4.65 / camera.aspect)
        camera.position.z = halfViewHeight / Math.tan(THREE.MathUtils.degToRad(camera.fov / 2))
        camera.updateProjectionMatrix()
        draw()
      },
      setMotion(enabled) {
        if (disposed) return
        if (enabled !== moving) {
          moving = enabled
          lastTime = 0
          renderer.setAnimationLoop(enabled ? animate : null)
        }
        if (!enabled) draw()
      },
      setPointer(x, y) {
        pointer.set(x, y)
      },
      dispose
    }
  } catch (error) {
    dispose()
    throw error
  }
}
