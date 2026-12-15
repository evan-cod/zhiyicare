import * as T from 'three'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { states, type PlannedRoom, type PlannedBed } from './floorPlan'

const oak = 0xc99468
const maple = 0xe6bf91
const ivory = 0xfffbef
const porcelain = 0xf8fbff
const brass = 0xac7950
const frame = 0x88a4b4
const charcoal = 0x455c6c
const palette = [0x35765b, 0x3f9270, 0x67ae78, 0x8abe78, 0x4d9d77]

/** Batch the small, repeated pieces by primitive. Only static instances are uploaded. */
function furnishings(group: T.Group) {
  const material = new T.MeshLambertMaterial()
  const batches = new Map<T.BufferGeometry, { matrix: T.Matrix4; color: number }[]>()
  const cube = new T.BoxGeometry()
  const round = new RoundedBoxGeometry(1, 1, 1, 2, 0.105)
  const cushion = new RoundedBoxGeometry(1, 1, 1, 3, 0.235)
  const drum = new T.CylinderGeometry(0.5, 0.5, 1, 24)
  const pot = new T.CylinderGeometry(0.5, 0.36, 1, 20)
  const shade = new T.CylinderGeometry(0.34, 0.5, 1, 20)
  const ball = new T.SphereGeometry(0.5, 12, 9)
  const leaf = new T.SphereGeometry(0.5, 10, 8)
  const vertices = leaf.attributes.position
  for (let i = 0; i < vertices.count; i++) {
    const y = vertices.getY(i)
    vertices.setXYZ(i, vertices.getX(i) * (1 - y * 0.75), y, vertices.getZ(i) * 0.13 - y * y * 0.65)
  }
  leaf.computeVertexNormals()
  const part =
    (shape: T.BufferGeometry) =>
    (color: number, x: number, y: number, z: number, w: number, h: number, d: number, rx = 0, ry = 0, rz = 0) => {
      const m = new T.Matrix4().makeRotationFromEuler(new T.Euler(rx, ry, rz, 'YXZ'))
      m.scale(new T.Vector3(w, h, d)).setPosition(x, y, z)
      if (!batches.has(shape)) batches.set(shape, [])
      batches.get(shape)!.push({ matrix: m, color })
    }
  const box = part(cube),
    soft = part(round),
    pillow = part(cushion),
    cylinder = part(drum),
    orb = part(ball)
  function finish() {
    for (const [geometry, parts] of batches) {
      const mesh = new T.InstancedMesh(geometry, material, parts.length)
      parts.forEach(({ matrix, color }, i) => {
        mesh.setMatrixAt(i, matrix)
        mesh.setColorAt(i, new T.Color(color))
      })
      mesh.castShadow = true
      mesh.receiveShadow = true
      group.add(mesh)
    }
  }
  function plant(x: number, y: number, z: number, s: number, seed = 0) {
    part(pot)(ivory, x, y + 0.2 * s, z, 0.49 * s, 0.4 * s, 0.49 * s)
    cylinder(0xe9e4d8, x, y + 0.394 * s, z, 0.51 * s, 0.07 * s, 0.51 * s)
    cylinder(0x70533b, x, y + 0.433 * s, z, 0.437 * s, 0.02 * s, 0.437 * s)
    for (let i = 0; i < 14; i++) {
      const a = i * 2.399 + seed
      const r = (0.19 + 0.09 * Math.sin(i * 3.32)) * s
      const l = (0.47 + 0.09 * Math.cos(i * 5.4)) * s
      const height = (0.6 + i * 0.041) * s
      const tilt = 1.22 - i * 0.062
      const dx = Math.sin(a),
        dz = Math.cos(a)
      const stemAngle = Math.atan2(r, height - 0.38 * s)
      cylinder(
        0x588949,
        x + (dx * r) / 2,
        y + (height + 0.38 * s) / 2,
        z + (dz * r) / 2,
        0.017 * s,
        Math.hypot(height - 0.38 * s, r),
        0.017 * s,
        stemAngle,
        a
      )
      part(leaf)(
        palette[(i + seed) % palette.length],
        x + dx * (r + l * Math.sin(tilt) * 0.24),
        y + height + l * Math.cos(tilt) * 0.24,
        z + dz * (r + l * Math.sin(tilt) * 0.24),
        0.224 * s,
        l,
        0.44 * s,
        tilt,
        a
      )
    }
  }
  function bed({ x, z, tone }: PlannedBed) {
    const { duvet, fold } = states[tone]
    for (const dx of [-0.48, 0.48])
      for (const dz of [-0.87, 0.87]) {
        cylinder(frame, x + dx, 0.18, z + dz, 0.066, 0.27, 0.066)
        cylinder(charcoal, x + dx, 0.075, z + dz, 0.14, 0.064, 0.14, 0, 0, Math.PI / 2)
      }
    soft(0x8298a7, x, 0.28, z, 1.23, 0.13, 2.3)
    soft(porcelain, x, 0.37, z, 1.28, 0.13, 2.31)
    soft(maple, x, 0.75, z - 1.17, 1.39, 1.04, 0.12)
    soft(0xf9f0df, x, 0.88, z - 1.095, 1.23, 0.63, 0.07)
    soft(0xf0f3fa, x, 0.515, z, 1.205, 0.255, 2.25)
    soft(porcelain, x, 0.64, z, 1.215, 0.045, 2.22)
    pillow(0xe1e9f0, x, 0.743, z - 0.812, 0.985, 0.207, 0.468, 0.18)
    pillow(porcelain, x, 0.775, z - 0.799, 0.95, 0.199, 0.47, 0.18)
    soft(duvet, x, 0.689, z + 0.337, 1.24, 0.195, 1.62)
    soft(fold, x, 0.774, z - 0.382, 1.246, 0.115, 0.235)
    soft(porcelain, x, 0.804, z - 0.477, 1.233, 0.052, 0.048)
    for (const dz of [0.786, 0.84]) box(fold, x, 0.787, z + dz, 1.09, 0.008, 0.016)
    for (const side of [-1, 1]) {
      const sx = x + side * 0.646
      for (const dz of [-0.767, -0.29, 0.205]) cylinder(0xc3d2db, sx, 0.63, z + dz, 0.035, 0.452, 0.035)
      soft(0xf7faff, sx, 0.859, z - 0.28, 0.072, 0.084, 1.12)
      soft(0xf1f4f7, sx, 0.719, z - 0.28, 0.052, 0.039, 1.024)
    }
    soft(maple, x, 0.498, z + 1.192, 1.36, 0.59, 0.096)
    soft(ivory, x, 0.506, z + 1.246, 1.175, 0.355, 0.031)
    soft(duvet, x, 0.622, z + 1.265, 0.34, 0.043, 0.015)
    // Two drawers, a reading light and a small pull on each bedside cabinet.
    const cx = x + 0.994,
      cz = z - 0.845
    soft(oak, cx, 0.378, cz, 0.531, 0.7, 0.579)
    for (const cy of [0.242, 0.543]) {
      soft(ivory, cx, cy, cz + 0.29, 0.492, 0.273, 0.041)
      soft(brass, cx, cy + 0.045, cz + 0.322, 0.124, 0.026, 0.027)
    }
    soft(maple, cx, 0.752, cz, 0.583, 0.07, 0.632)
    cylinder(brass, cx, 0.81, cz, 0.182, 0.027, 0.182)
    cylinder(brass, cx, 0.953, cz, 0.028, 0.275, 0.028)
    part(shade)(0xffe1a0, cx, 1.137, cz, 0.329, 0.249, 0.329)
    orb(0xffefc6, cx, 1.253, cz, 0.204, 0.042, 0.204)
  }
  function chair(x: number, z: number, side: number, cloth: number) {
    const a = -side * 0.5
    const at = (dx: number, dz: number) => [
      x + dx * Math.cos(a) + dz * Math.sin(a),
      z + dz * Math.cos(a) - dx * Math.sin(a)
    ]
    for (const dx of [-0.31, 0.31])
      for (const dz of [-0.278, 0.278]) {
        const [xx, zz] = at(dx, dz)
        cylinder(oak, xx, 0.138, zz, 0.067, 0.272, 0.067, 0, a)
      }
    pillow(cloth, x, 0.291, z, 0.968, 0.259, 0.887, 0, a)
    const [bx, bz] = at(0, 0.328)
    pillow(cloth, bx, 0.658, bz, 0.966, 0.821, 0.256, 0.105, a)
    const [sx, sz] = at(0, -0.06)
    pillow(0xf3e8cf, sx, 0.475, sz, 0.738, 0.16, 0.594, 0, a)
    for (const dx of [-0.414, 0.414]) {
      const [xx, zz] = at(dx, -0.009)
      pillow(cloth, xx, 0.547, zz, 0.161, 0.42, 0.79, 0, a)
    }
    const [px, pz] = at(side * 0.107, 0.137)
    pillow(0xffcc8d, px, 0.721, pz, 0.425, 0.395, 0.171, 0.24, a, 0.15)
    const tx = x - side * 0.959
    cylinder(brass, tx, 0.062, z, 0.371, 0.043, 0.371)
    cylinder(brass, tx, 0.285, z, 0.05, 0.461, 0.05)
    cylinder(maple, tx, 0.514, z, 0.655, 0.065, 0.655)
    box(0x428896, tx - 0.044, 0.573, z + 0.036, 0.261, 0.053, 0.329, 0, 0.24)
    box(ivory, tx - 0.05, 0.576, z + 0.035, 0.256, 0.029, 0.326, 0, 0.24)
    cylinder(porcelain, tx + 0.15, 0.607, z - 0.102, 0.122, 0.132, 0.122)
    cylinder(0x956b44, tx + 0.15, 0.674, z - 0.102, 0.097, 0.004, 0.097)
  }
  return { box, soft, cylinder, plant, chair, bed, finish }
}

function paintedSurface(
  group: T.Group,
  width: number,
  height: number,
  x: number,
  y: number,
  z: number,
  flat: boolean,
  paint: (ctx: CanvasRenderingContext2D) => void
) {
  const canvas = document.createElement('canvas')
  canvas.width = 1024
  canvas.height = Math.min(2048, Math.max(128, Math.round((1024 * height) / width)))
  const c = canvas.getContext('2d')!
  c.scale(canvas.width / width, canvas.height / height)
  c.translate(width / 2, height / 2)
  paint(c)
  const map = new T.CanvasTexture(canvas)
  map.colorSpace = T.SRGBColorSpace
  map.anisotropy = 4
  const material = flat ? new T.MeshLambertMaterial({ map }) : new T.MeshBasicMaterial({ map })
  const face = new T.Mesh(new T.PlaneGeometry(width, height), material)
  face.position.set(x, y, z)
  if (flat) face.rotation.x = -Math.PI / 2
  face.receiveShadow = flat
  group.add(face)
}

function parquet(group: T.Group, room: PlannedRoom, depth: number, side: number) {
  const w = room.width,
    l = -w / 2,
    top = -depth / 2
  paintedSurface(group, w, depth, 0, 0.004, 0, true, (c) => {
    c.fillStyle = '#d6ba9a'
    c.fillRect(l, top, w, depth)
    let random = 47
    const rand = () => {
      random = (random * 16807) % 2147483647
      return random / 2147483647
    }
    for (let z = top; z < depth / 2; z += 0.177) {
      for (let x = l - rand() * 1.52; x < w / 2; x += 1.52) {
        c.fillStyle = `hsl(${32 + rand() * 4} 53% ${81 + rand() * 7}%)`
        c.fillRect(x, z, 1.517, 0.173)
        c.fillStyle = '#ba7b3b12'
        for (let i = 0; i < 9; i++) c.fillRect(x + rand() * 0.65, z + rand() * 0.165, 0.18 + rand() * 0.68, 0.004)
      }
    }
    const occlusion = (x: number, z: number, rx: number, rz: number, strength: number) => {
      c.save()
      c.translate(x, z)
      c.scale(rx, rz)
      const g = c.createRadialGradient(0, 0, 0, 0, 0, 1)
      g.addColorStop(0, `rgba(63,40,25,${strength})`)
      g.addColorStop(0.57, `rgba(77,46,24,${strength * 0.56})`)
      g.addColorStop(1, 'rgba(90,60,30,0)')
      c.fillStyle = g
      c.fillRect(-1, -1, 2, 2)
      c.restore()
    }
    for (const bed of room.beds) {
      occlusion(bed.x, bed.z, 1.14, 1.87, 0.52)
      occlusion(bed.x + 0.99, bed.z - 0.85, 0.59, 0.66, 0.47)
    }
    for (const dx of [-1, 1]) {
      const g = c.createLinearGradient((dx * w) / 2, 0, dx * (w / 2 - 0.55), 0)
      g.addColorStop(0, '#73461e59')
      g.addColorStop(1, '#73461e00')
      c.fillStyle = g
      c.fillRect(l, top, w, depth - 0.86)
    }
    const g = c.createLinearGradient(0, top, 0, top + 0.88)
    g.addColorStop(0, '#70482777')
    g.addColorStop(1, '#70482700')
    c.fillStyle = g
    c.fillRect(l, top, w, depth)
    const front = depth / 2
    // A woven rug and border in the little sitting area, plus contact shadows.
    c.save()
    c.translate(side * (w / 2 - 1.27), front - 1.799)
    c.beginPath()
    c.roundRect(-1.073, -0.642, 2.146, 1.284, 0.185)
    c.fillStyle = '#c6b292'
    c.fill()
    c.strokeStyle = '#f6ebd8'
    c.lineWidth = 0.038
    c.stroke()
    c.clip()
    c.fillStyle = '#fff7e04a'
    for (let i = 0; i < 64; i++) c.fillRect(-1.1, i * 0.021 - 0.65, 2.2, 0.008)
    c.restore()
    occlusion(side * (w / 2 - 0.756), front - 1.755, 0.87, 0.793, 0.48)
    occlusion(side * (w / 2 - 1.715), front - 1.755, 0.451, 0.42, 0.34)
    occlusion(-side * (w / 2 - 0.55), front - 1.604, 0.654, 0.584, 0.47)
    c.fillStyle = '#ebe4d5'
    c.fillRect(l, front - 0.897, w, 0.9)
    c.fillStyle = '#cab496'
    c.fillRect(l, front - 0.906, w, 0.048)
    c.fillStyle = '#ffffffa0'
    c.fillRect(l, front - 0.858, w, 0.03)
  })
}

function landscape(group: T.Group, w: number, h: number, x: number, y: number, z: number, window: boolean) {
  paintedSurface(group, w, h, x, y, z, false, (c) => {
    c.scale(w, h)
    c.translate(-0.5, -0.5)
    const sky = c.createLinearGradient(0, 0, 0, 1)
    sky.addColorStop(0, window ? '#91d5fa' : '#ffedcf')
    sky.addColorStop(0.65, window ? '#ecfafc' : '#f9d6ac')
    sky.addColorStop(1, '#fff7d9')
    c.fillStyle = sky
    c.fillRect(0, 0, 1, 1)
    c.fillStyle = window ? '#fffcec' : '#f69c65'
    c.beginPath()
    c.ellipse(0.66, 0.323, (0.14 * h) / w, 0.14, 0, 0, 7)
    c.fill()
    const hills = window ? ['#c5e2e6', '#abd7c8', '#84b9a0'] : ['#dea689', '#69a9a9', '#447c8c']
    hills.forEach((color, i) => {
      c.fillStyle = color
      c.beginPath()
      c.moveTo(0, 1)
      for (let j = 0; j <= 120; j++) {
        const p = j / 120
        c.lineTo(p, 0.575 + i * 0.152 + 0.093 * Math.cos(p * 5 + i * 3.2) + 0.048 * Math.sin(p * 11 + i * 5.4))
      }
      c.lineTo(1, 1)
      c.fill()
    })
    if (window) {
      c.fillStyle = '#ffffff47'
      for (const x of [0.09, 0.145, 0.73]) {
        c.beginPath()
        c.moveTo(x, 0)
        c.lineTo(x + 0.042, 0)
        c.lineTo(x - 0.093, 1)
        c.lineTo(x - 0.134, 1)
        c.fill()
      }
    }
  })
}

/** An open-front room with a stepped partition so even the outer beds stay visible. */
export function makeRoom(room: PlannedRoom, depth: number, index: number) {
  const group = new T.Group()
  const { box, soft, cylinder, plant, chair, bed, finish } = furnishings(group)
  const w = room.width,
    half = w / 2,
    front = depth / 2,
    back = -front
  const side = index % 2 === 0 ? -1 : 1
  const upholstery = [0x57a3b1, 0xe8a773, 0x779ecf][index % 3]
  parquet(group, room, depth, side)
  // Layered cut edge and gallery walkway.
  soft(0x97b0c6, 0, -0.377, 0, w - 0.036, 0.147, depth - 0.014)
  box(0xeaf2fa, 0, -0.196, 0, w, 0.296, depth)
  box(ivory, 0, -0.035, 0, w, 0.07, depth)
  box(0xf9fbff, 0, 0.055, front - 0.068, w, 0.115, 0.137)
  box(0xc9d7e1, 0, 0.116, front - 0.072, w, 0.017, 0.126)
  box(0xefebe2, 0, 1.29, back + 0.083, w, 2.58, 0.166)
  box(porcelain, 0, 2.59, back + 0.09, w, 0.061, 0.213)
  box(maple, 0, 0.657, back + 0.181, w - 0.13, 1.314, 0.078)
  box(oak, 0, 0.073, back + 0.236, w - 0.16, 0.146, 0.071)
  box(ivory, 0, 1.31, back + 0.23, w - 0.16, 0.087, 0.09)
  for (const edge of [-1, 1]) {
    const x = edge * (half - 0.061)
    box(0xeaf2f3, x, 0.501, -0.45, 0.122, 1.002, depth - 0.9)
    box(porcelain, x, 1.015, -0.45, 0.13, 0.059, depth - 0.9)
    box(0xe6edf0, x, 1.794, back + 0.66, 0.122, 1.577, 1.32)
    box(porcelain, x, 2.589, back + 0.656, 0.131, 0.062, 1.34)
    box(maple, x - edge * 0.076, 0.685, -0.388, 0.06, 0.103, depth - 1.08)
    box(oak, x - edge * 0.079, 0.067, -0.45, 0.065, 0.135, depth - 0.9)
    box(0xd3e1e8, x, 0.526, front - 0.935, 0.145, 1.055, 0.109)
  }
  // Picture window, recessed sill, sliding frames and gathered fabric.
  const winW = Math.min(3.52, w * 0.545),
    wx = -side * 0.298
  box(0x89a1ac, wx, 1.951, back + 0.196, winW + 0.162, 1.177, 0.082)
  landscape(group, winW, 1.066, wx, 1.959, back + 0.244, true)
  for (const n of [-0.5, -0.167, 0.167, 0.5]) box(ivory, wx + winW * n, 1.962, back + 0.264, 0.045, 1.109, 0.048)
  for (const h of [1.417, 2.488]) box(ivory, wx, h, back + 0.269, winW + 0.151, 0.064, 0.055)
  box(maple, wx, 1.373, back + 0.271, winW + 0.337, 0.077, 0.386)
  cylinder(brass, wx, 2.51, back + 0.388, 0.041, winW + 0.641, 0.041, 0, 0, Math.PI / 2)
  for (const sign of [-1, 1]) {
    for (let i = 0; i < 5; i++) {
      const x = wx + sign * (winW * 0.5 - 0.088 + i * 0.07)
      cylinder(i % 2 === 0 ? 0xa6cfd3 : 0x82b3bd, x, 1.966, back + 0.36 + Math.cos(i * 3) * 0.045, 0.133, 1.108, 0.123)
    }
  }
  const ax = side * (half - 0.719)
  box(oak, ax, 1.934, back + 0.213, 0.77, 0.818, 0.102)
  box(ivory, ax, 1.934, back + 0.27, 0.711, 0.754, 0.025)
  landscape(group, 0.609, 0.65, ax, 1.934, back + 0.287, false)
  const stripX = -side * (half - 0.273)
  for (let i = -2; i <= 2; i++) box(i % 2 ? maple : oak, stripX + i * 0.052, 1.954, back + 0.204, 0.036, 1.201, 0.069)
  room.beds.forEach(bed)
  chair(side * (half - 0.756), front - 1.755, side, upholstery)
  plant(-side * (half - 0.55), 0, front - 1.604, 0.915, index)
  if (!room.beds.length) plant(0, 0, -0.58, 1.12, index + 2)
  finish()
  return group
}
