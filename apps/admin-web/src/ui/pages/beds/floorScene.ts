import * as T from 'three'
import type { FloorPlan } from './floorPlan'
import { makeRoom } from './roomModel'

export interface SceneHit {
  room: number
  bed?: number
}
export type FloorScene = ReturnType<typeof createFloorScene>

const clamp = T.MathUtils.clamp
const elevation = 0.721
const overhead = Math.PI / 2 - 0.001
const initialYaw = (count: number, narrow: boolean) =>
  -(narrow ? (count === 1 ? 0.68 : count === 2 ? 0.76 : 0.72) : count === 1 ? 0.55 : count === 2 ? 0.35 : 0.21)

/** A feathered contact shadow stays aligned with the base as the camera turns. */
function contactShadow() {
  const surface = document.createElement('canvas')
  surface.width = 1024
  surface.height = 512
  const c = surface.getContext('2d')!
  c.shadowColor = '#24466e88'
  c.shadowBlur = 45
  c.fillStyle = '#345479'
  c.fillRect(105, 98, 814, 316)
  c.shadowBlur = 12
  c.shadowColor = '#29466375'
  c.fillRect(111, 104, 802, 304)
  const map = new T.CanvasTexture(surface)
  return new T.Mesh(
    new T.PlaneGeometry(1, 1),
    new T.MeshBasicMaterial({ map, transparent: true, depthWrite: false, opacity: 0.65 })
  )
}

function disposeModel(group: T.Object3D) {
  const resources = new Set<{ dispose: () => void }>()
  group.traverse((node) => {
    if (!(node instanceof T.Mesh)) return
    if (node instanceof T.InstancedMesh) resources.add(node)
    resources.add(node.geometry)
    resources.add(node.material)
    if (node.material.map) resources.add(node.material.map)
  })
  resources.forEach((o) => o.dispose())
  group.clear()
}

/** The camera, hit testing and HTML pins use one projection. Render on change only. */
export function createFloorScene(canvas: HTMLCanvasElement, labels: HTMLElement) {
  const renderer = new T.WebGLRenderer({ canvas, alpha: true, antialias: true, powerPreference: 'low-power' })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
  renderer.setClearColor(0xffffff, 0)
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = T.PCFShadowMap
  renderer.shadowMap.autoUpdate = false
  const scene = new T.Scene(),
    model = new T.Group(),
    shadow = contactShadow()
  shadow.rotation.x = -Math.PI / 2
  const camera = new T.OrthographicCamera(-1, 1, 1, -1, 0.05, 200)
  const sun = new T.DirectionalLight(0xfff1dd, 2.06)
  sun.position.set(-6.5, 12, 4.8)
  sun.castShadow = true
  sun.shadow.mapSize.set(2048, 2048)
  sun.shadow.normalBias = 0.018
  sun.shadow.bias = -0.00032
  sun.shadow.radius = 3.4
  const fill = new T.DirectionalLight(0xd9edff, 0.71)
  fill.position.set(7, 5, 2)
  scene.add(model, shadow, sun, sun.target, fill, new T.HemisphereLight(0xf5faff, 0xe2e7f6, 1.85))
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
  const ray = new T.Raycaster(),
    ground = new T.Plane(new T.Vector3(0, 1, 0), 0)
  const v = new T.Vector3(),
    local = new T.Vector2()
  let plan: FloorPlan = { rooms: [], width: 0, depth: 0 }
  let focusId: number | null = null,
    width = 0,
    height = 0,
    frame = 0,
    closed = false
  const pins = new Map<string, HTMLElement>()
  const defaults = () => ({
    yaw: initialYaw(focusId === null ? plan.rooms.length : 1, width < 620),
    pitch: elevation,
    zoom: 1,
    panX: 0,
    panY: 0
  })
  let pose = defaults(),
    target = { ...pose },
    start = { ...pose },
    started = 0,
    duration = 0
  const keys = Object.keys(pose) as (keyof typeof pose)[]
  const scaleOf = (id: number) => plan.rooms.find((r) => r.id === id)
  // Fit the high back wall and low front separately to keep the model large in the viewport.
  function draw() {
    if (!width || !height || !plan.rooms.length || closed) return
    const room = focusId === null ? undefined : scaleOf(focusId)
    const sw = room?.width ?? plan.width,
      sd = plan.depth,
      cx = room?.x ?? 0
    const { yaw, pitch, zoom, panX, panY } = pose
    const sy = Math.sin(yaw),
      cy = Math.cos(yaw),
      sp = Math.sin(pitch),
      cp = Math.cos(pitch)
    const spanX = sw * cy + sd * Math.abs(sy)
    const baseY = (sw * Math.abs(sy) + sd * cy) * sp
    const spanY = baseY + 3.06 * cp
    const narrow = width < 620
    const padX = narrow ? 14 : 28
    const padTop = narrow ? 55 : 48
    const padBottom = narrow ? 68 : 60
    const scale = Math.max(0.05, Math.min((width - padX * 2) / spanX, (height - padTop - padBottom) / spanY)) * zoom
    const offsetY = (padTop - padBottom) * 0.5 + panY * height
    camera.left = (-width / 2 - panX * width) / scale
    camera.right = (width / 2 - panX * width) / scale
    camera.top = (height / 2 + offsetY) / scale
    camera.bottom = (-height / 2 + offsetY) / scale
    camera.position.set(cx + sy * cp * 54, 1.08 + sp * 54, cy * cp * 54)
    camera.lookAt(cx, 1.08, 0)
    camera.updateProjectionMatrix()
    camera.updateMatrixWorld()
    renderer.render(scene, camera)
    const place = (key: string, x: number, y: number, z: number, visible: boolean, offset = 0) => {
      const el = pins.get(key)
      if (!el) return
      v.set(x, y, z).project(camera)
      const sx = ((1 + v.x) * width) / 2,
        sy = ((1 - v.y) * height) / 2 + offset
      const show = visible && sx >= 10 && sx <= width - 10 && sy >= 13 && sy <= height - 12
      el.style.visibility = show ? 'visible' : 'hidden'
      if (show) el.style.transform = `translate3d(${sx.toFixed(1)}px,${sy.toFixed(1)}px,0) translate(-50%,-50%)`
    }
    for (const r of plan.rooms) {
      const show = focusId === null || r.id === focusId
      place('room-' + r.id, r.x, 0, sd / 2 - 0.34, show && focusId === null, 8)
      for (const b of r.beds) place('bed-' + b.id, r.x + b.x, 1.145, b.z + 0.08, show)
    }
  }
  function animate(now: number) {
    frame = 0
    const progress = duration ? clamp((now - started) / duration, 0, 1) : 1
    const eased = 1 - Math.pow(1 - progress, 3)
    for (const key of keys) pose[key] = T.MathUtils.lerp(start[key], target[key], eased)
    draw()
    if (progress < 1) frame = requestAnimationFrame(animate)
  }
  function move(next: Partial<typeof pose>, ms = 300) {
    start = { ...pose }
    target = { ...target, ...next }
    started = performance.now()
    duration = reduced.matches ? 0 : ms
    if (!frame) frame = requestAnimationFrame(animate)
  }
  function focus(id: number | null, entry = true) {
    focusId = id
    const room = id === null ? undefined : scaleOf(id)
    model.children.forEach((node, i) => {
      node.visible = !room || plan.rooms[i].id === id
    })
    const span = room?.width ?? plan.width
    shadow.position.set((room?.x ?? 0) + 0.06, -0.491, 0.136)
    shadow.scale.set(span * 1.26, plan.depth * 1.63, 1)
    const extent = Math.max(span, plan.depth) * 0.65 + 1.2
    const lightCamera = sun.shadow.camera
    sun.target.position.x = room?.x ?? 0
    sun.position.x = sun.target.position.x - 6.5
    Object.assign(lightCamera, {
      left: -extent,
      right: extent,
      top: extent,
      bottom: -extent,
      far: Math.max(40, extent * 2)
    })
    lightCamera.updateProjectionMatrix()
    renderer.shadowMap.needsUpdate = true
    target = defaults()
    if (entry && !reduced.matches) {
      pose = { ...target, zoom: 0.84, pitch: target.pitch - 0.111, yaw: target.yaw - 0.144 }
    }
    move(target, entry ? 560 : 310)
  }
  function setPlan(layout: FloorPlan, id: number | null) {
    disposeModel(model)
    plan = layout
    pins.clear()
    for (const el of labels.querySelectorAll<HTMLElement>('[data-pin]')) pins.set(el.dataset.pin!, el)
    layout.rooms.forEach((room, index) => {
      const group = makeRoom(room, layout.depth, index)
      group.position.x = room.x
      model.add(group)
    })
    focus(id)
  }
  function resize(w: number, h: number) {
    width = Math.floor(w)
    height = Math.floor(h)
    if (!width || !height) return
    renderer.setSize(width, height, false)
    draw()
  }
  function orbit(dx: number, dy: number) {
    move({ yaw: clamp(target.yaw - dx * 0.006, -1.1, 1.1), pitch: clamp(target.pitch + dy * 0.005, 0.47, overhead) }, 0)
  }
  function pan(dx: number, dy: number) {
    const bound = Math.max(0, (target.zoom - 1) * 0.5)
    move(
      { panX: clamp(target.panX + dx / width, -bound, bound), panY: clamp(target.panY + dy / height, -bound, bound) },
      0
    )
  }
  function zoom(factor: number, x = width / 2, y = height / 2, ms = 195) {
    const z = clamp(target.zoom * factor, 0.76, 2.6),
      ratio = z / target.zoom,
      limit = Math.max(0, (z - 1) * 0.5)
    move(
      {
        zoom: z,
        panX: clamp(target.panX * ratio + (x / width - 0.5) * (1 - ratio), -limit, limit),
        panY: clamp(target.panY * ratio + (y / height - 0.5) * (1 - ratio), -limit, limit)
      },
      ms
    )
  }
  function hitTest(x: number, y: number): SceneHit | null {
    if (!width || !height) return null
    ray.setFromCamera(local.set((x / width) * 2 - 1, 1 - (y / height) * 2), camera)
    // Test the mattress at its real height before falling back to the floor plane.
    ground.constant = -0.72
    if (ray.ray.intersectPlane(ground, v)) {
      for (const r of plan.rooms) {
        if (focusId !== null && focusId !== r.id) continue
        const bed = r.beds.find((b) => Math.abs(v.x - r.x - b.x) < 0.71 && Math.abs(v.z - b.z) < 1.26)
        if (bed) return { room: r.id, bed: bed.id }
      }
    }
    ground.constant = 0
    if (!ray.ray.intersectPlane(ground, v) || Math.abs(v.z) > plan.depth / 2) return null
    const room = plan.rooms.find((r) => (focusId === null || focusId === r.id) && Math.abs(v.x - r.x) < r.width / 2)
    return room ? { room: room.id } : null
  }
  function dispose() {
    closed = true
    cancelAnimationFrame(frame)
    pins.clear()
    disposeModel(model)
    disposeModel(shadow)
    sun.shadow.dispose()
    scene.clear()
    renderer.dispose()
    renderer.forceContextLoss()
  }
  return {
    setPlan,
    resize,
    orbit,
    pan,
    zoom,
    focus,
    hitTest,
    dispose,
    overhead: () => move({ yaw: 0, pitch: overhead, panX: 0, panY: 0, zoom: 1 }, 450),
    reset: () => move(defaults(), 430)
  }
}
