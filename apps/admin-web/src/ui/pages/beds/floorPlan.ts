import { bedLabel, bedTone, floorBedCount, type BedTone } from '@/features/beds/composables/useBedLayout'
import type { Bed, Building, Room, StructureBed, StructureBuilding, StructureRoom } from '@/features/beds/api/beds'

export type SpaceTone = BedTone | 'enabled'
export const states = {
  occupied: { label: '已入住', icon: 'user', duvet: 0x578fdf, fold: 0xadcdfa },
  free: { label: '空闲', icon: 'plus', duvet: 0x56c7ad, fold: 0xb2ebd8 },
  opaque: { label: '信息受限', icon: 'lock', duvet: 0x988ac5, fold: 0xd4c7ef },
  disabled: { label: '停用', icon: 'minus', duvet: 0x9caab5, fold: 0xdbe1e5 },
  enabled: { label: '已启用', icon: 'check', duvet: 0x6b9ee4, fold: 0xc4e0fb }
} as const

export function bedNumber(value: string) {
  return /床$/.test(value) ? value : `${value}床`
}

export function buildingCapacity(building: Building | StructureBuilding) {
  return building.floors.reduce((count, floor) => count + floorBedCount(floor), 0)
}

export function describeBed(bed: Bed | StructureBed, occupancy: boolean) {
  const detail = occupancy && 'occupancy' in bed ? bed : null
  const tone: SpaceTone = detail ? bedTone(detail) : bed.status === 'DISABLED' ? 'disabled' : 'enabled'
  return { id: bed.id, number: bedNumber(bed.bedNo), tone, label: detail ? bedLabel(detail) : states[tone].label }
}

// Positions are local to the cutaway model. The API only establishes room membership and order.
export function planRooms(rooms: (Room | StructureRoom)[], occupancy: boolean) {
  const rows = Math.max(1, ...rooms.map((room) => Math.ceil(room.beds.length / 4)))
  const depth = 5.65 + (rows - 1) * 3.8
  const widths = rooms.map((room) => Math.max(4.35, 1.12 + Math.min(4, room.beds.length) * 2.02))
  const width = widths.reduce((a, b) => a + b, 0)
  let left = -width / 2
  const layout = rooms.map((room, index) => {
    const span = widths[index]
    const x = left + span / 2
    left += span
    const beds = room.beds.map((bed, i) => {
      const row = Math.floor(i / 4)
      const columns = Math.min(4, room.beds.length - row * 4)
      return {
        ...describeBed(bed, occupancy),
        x: ((i % 4) - (columns - 1) / 2) * 2.02,
        z: -depth / 2 + 1.67 + row * 3.8
      }
    })
    return { id: room.id, no: room.roomNo, name: room.name, x, width: span, beds }
  })
  return { width, depth, rooms: layout }
}
export type FloorPlan = ReturnType<typeof planRooms>
export type PlannedRoom = FloorPlan['rooms'][number]
export type PlannedBed = PlannedRoom['beds'][number]
