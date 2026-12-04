import * as THREE from 'three'

type Point = [number, number, number]
type Own = <T extends { dispose: () => void }>(resource: T) => T

interface AnatomicalHeartOptions {
  glass: THREE.Material
  vesselGlass: THREE.Material
  veinMaterial: THREE.Material
  own: Own
}

/** A sculptural anatomical heart, with one continuous ventricular surface and open vessels. */
export function createAnatomicalHeart({ glass, vesselGlass, veinMaterial, own }: AnatomicalHeartOptions): THREE.Group {
  const heart = new THREE.Group()
  heart.name = 'anatomical-glass-heart'

  // The apex leans left anatomically (right in this anterior view). A continuous surface
  // avoids the hard intersection rings that overlapping transparent ellipsoids create.
  function surface(phi: number, theta: number, lift = 0): THREE.Vector3 {
    const latitude = Math.cos(phi)
    const ring = Math.sin(phi)
    const side = Math.cos(theta)
    const front = Math.sin(theta)
    const lower = (1 - latitude) / 2
    const leftShoulder = Math.exp(-Math.pow((phi - 0.87) / 0.53, 2)) * (1 - side) * 0.105
    const rightVentricle = Math.exp(-Math.pow((phi - 1.62) / 0.66, 2)) * (1 + side) * 0.065
    // A broad superior half narrows toward the oblique apex, rather than an egg silhouette.
    const width = Math.pow(ring, 0.82 + lower * 0.58) * (1 + latitude * 0.24)
    const centerX = -0.13 + Math.pow(lower, 1.7) * 0.8
    const shoulderLift = leftShoulder * ring * 0.8
    // Broad, low relief catches the studio light on two anterior ventricular volumes.
    // All relief changes depth only, preserving the approved outer silhouette.
    const anterior = Math.pow(Math.max(0, front), 2)
    const leftVolume = Math.exp(-Math.pow((phi - 1.65) / 0.76, 2) - Math.pow((theta - 1.03) / 0.5, 2)) * 0.09
    const rightVolume = Math.exp(-Math.pow((phi - 1.38) / 0.66, 2) - Math.pow((theta - 2.05) / 0.58, 2)) * 0.065
    const grooveAngle = 2.035 - phi * 0.42 + Math.sin(phi * 3.4) * 0.025
    const groove = Math.exp(-Math.pow((theta - grooveAngle) / 0.17, 2)) * ring * ring * 0.112
    const coronaryBand = 1.07 + Math.sin(theta * 1.4) * 0.045
    const coronaryGroove = Math.exp(-Math.pow((phi - coronaryBand) / 0.065, 2)) * anterior * 0.024
    // Two subtle auricular folds are part of the same surface, with no overlapping glass shells.
    const auricularFold =
      Math.exp(-Math.pow((phi - 0.79) / 0.2, 2) - Math.pow((theta - 2.27) / 0.35, 2)) * 0.065 +
      Math.exp(-Math.pow((phi - 0.75) / 0.19, 2) - Math.pow((theta - 0.85) / 0.29, 2)) * 0.04
    const frontLobes = Math.max(0, front) * Math.pow(ring, 1.2) * (0.035 + 0.03 * Math.cos(theta * 2 + 0.6))
    const relief = (leftVolume + rightVolume + auricularFold) * anterior - coronaryGroove
    return new THREE.Vector3(
      centerX + side * width * 1.02 * (1 + leftShoulder + rightVentricle),
      -0.43 + latitude * 1.32 + shoulderLift - ring * side * 0.075,
      Math.pow(ring, 0.92) * front * (0.65 + side * 0.035) + frontLobes + relief - groove + (front > 0 ? lift : -lift)
    )
  }

  const bodyGeometry = own(new THREE.SphereGeometry(1, 96, 72))
  const position = bodyGeometry.getAttribute('position')
  const uv = bodyGeometry.getAttribute('uv')
  for (let i = 0; i < position.count; i++) {
    const point = surface((1 - uv.getY(i)) * Math.PI, (1 - uv.getX(i)) * Math.PI * 2)
    position.setXYZ(i, point.x, point.y, point.z)
  }
  bodyGeometry.computeVertexNormals()
  bodyGeometry.computeBoundingSphere()
  const body = new THREE.Mesh(bodyGeometry, glass)
  body.name = 'asymmetric-ventricles'
  heart.add(body)

  function vessel(points: Point[], startRadius: number, endRadius = startRadius, name = 'open-vessel') {
    const path = new THREE.CatmullRomCurve3(
      points.map(([x, y, z]) => new THREE.Vector3(x, y > 0.72 ? 0.72 + (y - 0.72) * 0.78 : y, z))
    )
    const along = 64
    const around = 24
    const frames = path.computeFrenetFrames(along, false)
    const vertices: number[] = []
    const indices: number[] = []
    const stride = around + 1
    const layerSize = (along + 1) * stride
    const radiusAt = (t: number) => {
      const organic =
        Math.sin(t * Math.PI) * (Math.sin(t * Math.PI * 2.6 + 0.4) * 0.025 + Math.sin(t * Math.PI * 5.2) * 0.01)
      const flare = THREE.MathUtils.smoothstep(t, 0.82, 1) * 0.075
      return THREE.MathUtils.lerp(startRadius, endRadius, t) * (1 + organic + flare)
    }
    for (let wall = 0; wall < 2; wall++) {
      for (let i = 0; i <= along; i++) {
        const t = i / along
        const center = path.getPointAt(t)
        const radius = radiusAt(t) * (wall === 0 ? 1 : 0.74)
        for (let j = 0; j <= around; j++) {
          const angle = (j / around) * Math.PI * 2
          const offset = frames.normals[i]!.clone().multiplyScalar(Math.cos(angle) * radius)
          offset.addScaledVector(frames.binormals[i]!, Math.sin(angle) * radius)
          vertices.push(center.x + offset.x, center.y + offset.y, center.z + offset.z)
        }
      }
      for (let i = 0; i < along; i++) {
        for (let j = 0; j < around; j++) {
          const a = wall * layerSize + i * stride + j
          const b = a + 1
          const c = a + stride
          const d = c + 1
          if (wall === 0) indices.push(a, b, c, b, d, c)
          else indices.push(a, c, b, b, c, d)
        }
      }
    }
    // The root remains an annulus inside the heart. At the exposed end a rounded
    // half-torus joins the flared outer wall to the lumen, like a thick polished glass lip.
    for (let j = 0; j < around; j++) {
      const inner = layerSize + j
      indices.push(j, inner, j + 1, j + 1, inner, inner + 1)
    }
    const lipSegments = 8
    const tip = path.getPointAt(1)
    const outerRadius = radiusAt(1)
    const lipRadius = outerRadius * 0.13
    const meanRadius = outerRadius - lipRadius
    const lipRings = [along * stride]
    for (let step = 1; step < lipSegments; step++) {
      lipRings.push(vertices.length / 3)
      const arc = (step / lipSegments) * Math.PI
      const radius = meanRadius + Math.cos(arc) * lipRadius
      const forward = Math.sin(arc) * lipRadius
      for (let j = 0; j <= around; j++) {
        const angle = (j / around) * Math.PI * 2
        const point = tip.clone().addScaledVector(frames.tangents[along]!, forward)
        point.addScaledVector(frames.normals[along]!, Math.cos(angle) * radius)
        point.addScaledVector(frames.binormals[along]!, Math.sin(angle) * radius)
        vertices.push(point.x, point.y, point.z)
      }
    }
    lipRings.push(layerSize + along * stride)
    for (let step = 0; step < lipSegments; step++) {
      for (let j = 0; j < around; j++) {
        const a = lipRings[step]! + j
        const b = a + 1
        const c = lipRings[step + 1]! + j
        const d = c + 1
        indices.push(a, b, c, b, d, c)
      }
    }
    const geometry = own(new THREE.BufferGeometry())
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3))
    geometry.setIndex(indices)
    geometry.computeVertexNormals()
    const mesh = new THREE.Mesh(geometry, vesselGlass)
    mesh.name = name
    heart.add(mesh)
  }

  // Aortic arch sits behind the pulmonary trunk; the three upper branches have thick rims.
  vessel(
    [
      [-0.26, 0.4, -0.16],
      [-0.3, 1.08, -0.18],
      [-0.18, 1.67, -0.23],
      [0.26, 1.84, -0.3],
      [0.69, 1.55, -0.38],
      [0.82, 0.69, -0.4]
    ],
    0.32,
    0.26,
    'aortic-arch'
  )
  vessel(
    [
      [-0.24, 1.52, -0.22],
      [-0.38, 1.9, -0.2],
      [-0.42, 2.19, -0.03]
    ],
    0.14,
    0.16,
    'brachiocephalic-opening'
  )
  vessel(
    [
      [0.08, 1.77, -0.28],
      [0.08, 2.06, -0.21],
      [0.13, 2.31, -0.03]
    ],
    0.125,
    0.14,
    'carotid-opening'
  )
  vessel(
    [
      [0.39, 1.75, -0.32],
      [0.55, 2.01, -0.24],
      [0.64, 2.23, -0.04]
    ],
    0.115,
    0.13,
    'subclavian-opening'
  )
  vessel(
    [
      [-0.82, 0.21, -0.12],
      [-0.9, 0.81, -0.06],
      [-0.96, 1.37, 0.12]
    ],
    0.245,
    0.22,
    'superior-vena-cava'
  )
  vessel(
    [
      [0.12, 0.36, 0.27],
      [0.01, 0.83, 0.42],
      [0.28, 1.17, 0.43],
      [0.77, 1.34, 0.37],
      [1.3, 1.47, 0.48]
    ],
    0.265,
    0.205,
    'pulmonary-trunk'
  )
  vessel(
    [
      [0.46, 1.17, 0.32],
      [0.93, 0.99, 0.23],
      [1.39, 0.96, 0.38]
    ],
    0.18,
    0.17,
    'pulmonary-artery-branch'
  )
  vessel(
    [
      [0.79, 0.39, -0.12],
      [1.08, 0.54, -0.07],
      [1.33, 0.63, 0.1]
    ],
    0.17,
    0.145,
    'pulmonary-vein'
  )

  function coronary(samples: [number, number][], radius: number, tipRadius: number, name: string) {
    const coordinates = new THREE.CatmullRomCurve3(samples.map(([phi, theta]) => new THREE.Vector3(phi, theta, 0)))
    const radiusAt = (t: number) => THREE.MathUtils.lerp(radius, tipRadius, Math.pow(t, 0.8))
    // Projection in surface coordinates keeps every curved branch attached to the glass.
    class SurfaceCoronaryCurve extends THREE.Curve<THREE.Vector3> {
      constructor() {
        super()
      }
      getPoint(t: number, target = new THREE.Vector3()): THREE.Vector3 {
        const point = coordinates.getPoint(t)
        const delta = 0.002
        const alongTheta = surface(point.x, point.y + delta).sub(surface(point.x, point.y - delta))
        const alongPhi = surface(point.x + delta, point.y).sub(surface(point.x - delta, point.y))
        const normal = alongTheta.cross(alongPhi).normalize()
        return target.copy(surface(point.x, point.y)).addScaledVector(normal, radiusAt(t) * 0.42)
      }
    }
    const path = new SurfaceCoronaryCurve()
    const segments = Math.max(24, samples.length * 10)
    const radialSegments = 8
    const geometry = own(new THREE.TubeGeometry(path, segments, 1, radialSegments, false))
    const vertices = geometry.getAttribute('position')
    const center = new THREE.Vector3()
    for (let i = 0; i <= segments; i++) {
      const progress = i / segments
      path.getPointAt(progress, center)
      const width = radiusAt(path.getUtoTmapping(progress, 0))
      for (let j = 0; j <= radialSegments; j++) {
        const index = i * (radialSegments + 1) + j
        vertices.setXYZ(
          index,
          center.x + (vertices.getX(index) - center.x) * width,
          center.y + (vertices.getY(index) - center.y) * width,
          center.z + (vertices.getZ(index) - center.z) * width
        )
      }
    }
    geometry.computeVertexNormals()
    geometry.computeBoundingSphere()
    const mesh = new THREE.Mesh(geometry, veinMaterial)
    mesh.name = name
    heart.add(mesh)
    return coordinates
  }

  // Small changes in direction follow the relief; the arteries taper as they descend.
  const descending = coronary(
    [
      [0.85, 1.81],
      [1.06, 1.61],
      [1.29, 1.52],
      [1.51, 1.43],
      [1.73, 1.34],
      [1.94, 1.24],
      [2.17, 1.12],
      [2.38, 0.99],
      [2.6, 0.88]
    ],
    0.029,
    0.004,
    'anterior-coronary-artery'
  )

  // Each branch starts on its parent's interpolated centerline rather than near it.
  function branch(
    parent: THREE.CatmullRomCurve3,
    location: number,
    continuation: [number, number][],
    radius: number,
    name: string
  ) {
    const root = parent.getPoint(location)
    return coronary([[root.x, root.y], ...continuation], radius, 0.002, name)
  }

  const circumflex = branch(
    descending,
    0.13,
    [
      [1.08, 1.93],
      [1.12, 2.2],
      [1.19, 2.47],
      [1.31, 2.7],
      [1.46, 2.83]
    ],
    0.024,
    'circumflex-coronary-artery'
  )
  const rightCoronary = branch(
    descending,
    0.13,
    [
      [1.04, 1.31],
      [1.08, 1.04],
      [1.19, 0.77],
      [1.39, 0.55],
      [1.65, 0.42],
      [1.91, 0.43]
    ],
    0.022,
    'right-coronary-artery'
  )

  const firstDiagonal = branch(
    descending,
    0.3,
    [
      [1.47, 1.77],
      [1.66, 1.91],
      [1.84, 1.99],
      [2.03, 2.1]
    ],
    0.016,
    'first-diagonal-branch'
  )
  branch(
    descending,
    0.53,
    [
      [1.97, 1.53],
      [2.13, 1.73],
      [2.33, 1.77]
    ],
    0.012,
    'second-diagonal-branch'
  )
  branch(
    descending,
    0.72,
    [
      [2.23, 0.83],
      [2.4, 0.66],
      [2.58, 0.6]
    ],
    0.009,
    'apical-coronary-branch'
  )
  branch(
    circumflex,
    0.52,
    [
      [1.37, 2.37],
      [1.61, 2.48],
      [1.88, 2.52]
    ],
    0.012,
    'obtuse-marginal-branch'
  )
  branch(
    circumflex,
    0.26,
    [
      [0.96, 2.04],
      [0.83, 2.13],
      [0.75, 2.33]
    ],
    0.009,
    'atrial-coronary-branch'
  )
  branch(
    rightCoronary,
    0.56,
    [
      [1.54, 0.87],
      [1.73, 0.98],
      [1.96, 0.94]
    ],
    0.011,
    'right-marginal-branch'
  )
  branch(
    firstDiagonal,
    0.48,
    [
      [1.68, 2.16],
      [1.8, 2.32]
    ],
    0.007,
    'fine-diagonal-branch'
  )
  return heart
}
