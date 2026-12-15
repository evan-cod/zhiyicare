<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, useId } from 'vue'
import type { CareSculpture } from './scene/careSculpture'

const host = ref<HTMLDivElement>()
const canvas = ref<InstanceType<typeof window.HTMLCanvasElement>>()
const ready = ref(false)
const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)')
const id = `sculpture-${useId()}`
let sculpture: CareSculpture | undefined
let resizeObserver: ResizeObserver | undefined
let intersectionObserver: IntersectionObserver | undefined
let gone = false
let inView = true
let contextUnavailable = false
let restoring = false
let restoreFrame = 0
let generation = 0

function syncMotion() {
  sculpture?.setMotion(ready.value && !contextUnavailable && !document.hidden && inView && !reduceMotion?.matches)
}
function pointerMove(event: InstanceType<typeof window.PointerEvent>) {
  if (reduceMotion?.matches || !ready.value || contextUnavailable || event.pointerType === 'touch' || !host.value)
    return
  const bounds = host.value.getBoundingClientRect()
  if (!bounds.width || !bounds.height) return
  sculpture?.setPointer(
    ((event.clientX - bounds.left) / bounds.width - 0.5) * 2,
    ((event.clientY - bounds.top) / bounds.height - 0.5) * 2
  )
}
function resetPointer() {
  sculpture?.setPointer(0, 0)
}
function contextLost(event: Event) {
  event.preventDefault()
  if (gone) return
  generation += 1
  contextUnavailable = true
  restoring = false
  if (restoreFrame) cancelAnimationFrame(restoreFrame)
  restoreFrame = 0
  ready.value = false
  sculpture?.setMotion(false)
}
function contextRestored() {
  if (gone || !contextUnavailable || restoring) return
  restoring = true
  const request = ++generation
  // Vue's listener runs before Three's own context restoration listener.
  // Wait for it to finish, then regenerate the GPU-only environment textures.
  restoreFrame = requestAnimationFrame(() => {
    restoreFrame = 0
    if (gone || request !== generation) return
    contextUnavailable = false
    const previous = sculpture
    sculpture = undefined
    previous?.dispose(false)
    void initializeScene(request).finally(() => {
      if (request === generation) restoring = false
    })
  })
}
function resize() {
  if (gone || contextUnavailable || !host.value || !sculpture) return
  const { clientWidth: width, clientHeight: height } = host.value
  if (!width || !height) {
    ready.value = false
    syncMotion()
    return
  }
  try {
    sculpture.resize(width, height)
    ready.value = true
    syncMotion()
  } catch {
    const failed = sculpture
    sculpture = undefined
    ready.value = false
    failed.dispose(false)
  }
}

async function initializeScene(request: number) {
  let candidate: CareSculpture | undefined
  try {
    const { createCareSculpture } = await import('./scene/careSculpture')
    if (gone || request !== generation || contextUnavailable || !canvas.value || !host.value) return
    candidate = createCareSculpture(canvas.value)
    if (gone || request !== generation || contextUnavailable) {
      candidate.dispose(false)
      return
    }
    sculpture = candidate
    resize()
  } catch {
    if (sculpture === candidate) sculpture = undefined
    candidate?.dispose(false)
    if (!gone && request === generation) ready.value = false
  }
}

onMounted(() => {
  if (!window.WebGL2RenderingContext || !canvas.value || !host.value) return
  reduceMotion?.addEventListener('change', syncMotion)
  document.addEventListener('visibilitychange', syncMotion)
  window.addEventListener('resize', resize)
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(resize)
    resizeObserver.observe(host.value)
  }
  if (typeof IntersectionObserver !== 'undefined') {
    intersectionObserver = new IntersectionObserver(([entry]) => {
      if (gone) return
      inView = entry?.isIntersecting ?? false
      syncMotion()
    })
    intersectionObserver.observe(host.value)
  }
  void initializeScene(++generation)
})

onBeforeUnmount(() => {
  gone = true
  generation += 1
  if (restoreFrame) cancelAnimationFrame(restoreFrame)
  resizeObserver?.disconnect()
  intersectionObserver?.disconnect()
  reduceMotion?.removeEventListener('change', syncMotion)
  document.removeEventListener('visibilitychange', syncMotion)
  window.removeEventListener('resize', resize)
  sculpture?.dispose()
  sculpture = undefined
})
</script>

<template>
  <div
    ref="host"
    class="care-sculpture"
    :class="{ 'is-ready': ready }"
    :data-renderer="ready ? 'webgl' : 'static'"
    @pointermove="pointerMove"
    @pointerleave="resetPointer"
  >
    <div class="sculpture-aura" aria-hidden="true"></div>
    <svg class="sculpture-fallback" viewBox="0 0 720 560" aria-hidden="true">
      <defs>
        <linearGradient :id="`${id}-glass`" x1="0" y1="0" x2="1" y2=".7">
          <stop stop-color="#ffffff" />
          <stop offset=".15" stop-color="#e6f6ff" />
          <stop offset=".35" stop-color="#8fbce7" />
          <stop offset=".51" stop-color="#edfaff" />
          <stop offset=".7" stop-color="#aac6ef" />
          <stop offset=".87" stop-color="#76a4d7" />
          <stop offset="1" stop-color="#edf8ff" />
        </linearGradient>
        <linearGradient :id="`${id}-dna`" x1="0" y1="0" x2="1" y2=".2">
          <stop stop-color="#6d96d8" />
          <stop offset=".26" stop-color="#c8d7ff" />
          <stop offset=".43" stop-color="#f6fdff" />
          <stop offset=".64" stop-color="#8dbee9" />
          <stop offset="1" stop-color="#5c88ce" />
        </linearGradient>
        <radialGradient :id="`${id}-chamber`" cx=".34" cy=".25" r=".85">
          <stop stop-color="#ffffff" stop-opacity=".9" />
          <stop offset=".33" stop-color="#d7efff" stop-opacity=".68" />
          <stop offset=".68" stop-color="#86b4e4" stop-opacity=".8" />
          <stop offset=".88" stop-color="#b5d5f4" stop-opacity=".9" />
          <stop offset="1" stop-color="#e4f6ff" />
        </radialGradient>
        <linearGradient :id="`${id}-vessel`" x1="0" y1="0" x2="1" y2="0">
          <stop stop-color="#6a9cce" />
          <stop offset=".2" stop-color="#b7d9f3" />
          <stop offset=".47" stop-color="#fcffff" />
          <stop offset=".75" stop-color="#bddcf1" />
          <stop offset="1" stop-color="#6f9ed1" />
        </linearGradient>
        <filter :id="`${id}-soft`" x="-30%" y="-80%" width="160%" height="260%">
          <feGaussianBlur stdDeviation="12" />
        </filter>
        <filter :id="`${id}-pulse-glow`" x="-15%" y="-30%" width="130%" height="160%">
          <feGaussianBlur stdDeviation="5" />
        </filter>
      </defs>
      <ellipse cx="385" cy="492" rx="163" ry="15" fill="#4e84bd" opacity=".2" :filter="`url(#${id}-soft)`" />
      <g transform="translate(12 16) rotate(-8 160 265)" fill="none" stroke-linecap="round">
        <g :stroke="`url(#${id}-dna)`" stroke-width="7" opacity=".75">
          <path
            d="M138 91 198 91M116 122 220 122M120 153 216 153M149 184 187 184M177 215 159 215M208 246 128 246M220 277 116 277M204 308 132 308M174 339 162 339M143 370 193 370M117 401 219 401M121 432 215 432"
          />
        </g>
        <g :stroke="`url(#${id}-dna)`" stroke-width="19">
          <path d="M168 63C95 109 95 153 168 199S241 289 168 335S95 425 168 471" />
          <path d="M168 63C241 109 241 153 168 199S95 289 168 335S241 425 168 471" />
        </g>
        <g stroke="#f6fdff" stroke-width="3" opacity=".84">
          <path d="M165 65C105 106 99 142 141 178M184 213C232 248 235 281 195 315M146 351C102 384 101 418 143 454" />
          <path d="M185 77C230 110 234 143 197 177M149 213C102 245 100 282 143 316M187 352C230 384 234 420 192 453" />
        </g>
      </g>
      <g transform="rotate(-10 411 310)">
        <path
          d="M349 238C323 216 319 188 326 158L338 108 375 114 366 167C361 191 370 207 387 224Z"
          :fill="`url(#${id}-vessel)`"
          stroke="#cde9fc"
          stroke-width="1.5"
        />
        <ellipse
          cx="356"
          cy="111"
          rx="19"
          ry="7"
          fill="#709eca"
          stroke="#effbff"
          stroke-width="3"
          transform="rotate(8 356 111)"
        />
        <path
          d="M378 236C365 204 365 170 378 146C391 122 423 115 448 126C477 138 490 165 481 199L468 242 430 230 441 190C446 174 439 164 427 162C415 159 405 165 402 177C397 194 405 211 413 229Z"
          :fill="`url(#${id}-glass)`"
          stroke="#e4f7ff"
          stroke-width="2"
        />
        <g :fill="`url(#${id}-vessel)`" stroke="#e4f7ff" stroke-width="1.5">
          <path d="M386 143 378 100 402 96 414 135Z" />
          <path d="M415 132 419 86 444 88 441 139Z" />
          <path d="M443 144 459 106 481 116 465 156Z" />
        </g>
        <g fill="#83aed5" stroke="#f0fbff" stroke-width="2.5">
          <ellipse cx="390" cy="98" rx="12" ry="4.5" transform="rotate(-10 390 98)" />
          <ellipse cx="432" cy="87" rx="12.5" ry="4.5" transform="rotate(5 432 87)" />
          <ellipse cx="470" cy="111" rx="12" ry="4.5" transform="rotate(25 470 111)" />
        </g>
        <path
          d="M365 218C334 194 307 213 292 240C272 276 282 323 304 360C328 401 373 438 411 472C425 484 438 476 447 459C466 426 484 395 500 360C517 324 520 288 503 259C488 233 463 225 438 236C415 223 387 213 365 218Z"
          :fill="`url(#${id}-chamber)`"
          stroke="#deefff"
          stroke-width="2.5"
        />
        <path
          d="M358 225C324 220 303 245 299 279C296 310 311 348 335 379C356 406 385 432 413 455C391 408 378 373 376 335C372 291 390 252 358 225Z"
          fill="#9ec5eb"
          fill-opacity=".38"
          stroke="#eefaff"
          stroke-opacity=".7"
          stroke-width="1.7"
        />
        <path
          d="M438 247C469 234 493 254 500 282C512 326 489 370 465 413C452 435 439 456 426 469C424 420 419 374 421 331C423 294 418 268 438 247Z"
          fill="#dfedff"
          fill-opacity=".43"
        />
        <path
          d="M395 279C391 256 399 230 418 216C435 203 460 198 482 197L530 196 529 231 482 231C466 231 453 234 447 243C440 253 442 268 443 282Z"
          :fill="`url(#${id}-vessel)`"
          stroke="#e4f7ff"
          stroke-width="1.8"
        />
        <ellipse cx="530" cy="213" rx="7" ry="17" fill="#719cc9" stroke="#effbff" stroke-width="3" />
        <path
          d="M447 250C465 237 483 241 499 246L528 257 518 284 488 273C473 268 463 272 454 286Z"
          :fill="`url(#${id}-glass)`"
          stroke="#ddf3ff"
          stroke-width="1.5"
        />
        <ellipse
          cx="523"
          cy="270"
          rx="6"
          ry="14"
          fill="#80abd2"
          stroke="#effbff"
          stroke-width="2.5"
          transform="rotate(19 523 270)"
        />
        <g fill="none" stroke-linecap="round">
          <path
            d="M393 262C374 288 381 317 391 345C404 380 415 415 419 458"
            stroke="#ffffff"
            stroke-opacity=".75"
            stroke-width="4"
          />
          <path
            d="M388 307C363 310 347 325 337 346M389 325C415 314 441 310 468 320M401 369C381 374 370 391 365 405M406 386C429 373 448 363 467 358"
            stroke="#e7faff"
            stroke-opacity=".85"
            stroke-width="2"
          />
          <path
            d="M336 238C312 249 304 272 309 297M451 291C469 286 489 300 491 319"
            stroke="#ffffff"
            stroke-opacity=".8"
            stroke-width="5"
          />
          <path
            d="M389 152C400 130 428 128 446 140M343 123 336 165"
            stroke="#ffffff"
            stroke-opacity=".78"
            stroke-width="3"
          />
        </g>
      </g>
      <g fill="none" stroke-linecap="round" stroke-linejoin="round">
        <path
          d="M76 329H264L280 312 298 349 318 329H345L371 236 397 411 421 292 438 329H641"
          stroke="#78edff"
          stroke-width="13"
          opacity=".8"
          :filter="`url(#${id}-pulse-glow)`"
        />
        <path
          d="M76 329H264L280 312 298 349 318 329H345L371 236 397 411 421 292 438 329H641"
          stroke="#a6fbff"
          stroke-width="5.5"
        />
        <path
          d="M76 329H264L280 312 298 349 318 329H345L371 236 397 411 421 292 438 329H641"
          stroke="#f5ffff"
          stroke-width="2.5"
        />
      </g>
    </svg>
    <canvas
      ref="canvas"
      class="sculpture-canvas"
      aria-hidden="true"
      @webglcontextlost="contextLost"
      @webglcontextrestored="contextRestored"
    ></canvas>
  </div>
</template>

<style scoped>
.care-sculpture {
  position: relative;
  width: 100%;
  min-height: 500px;
  flex: 1;
  isolation: isolate;
}
.sculpture-aura {
  position: absolute;
  inset: 7% -12% -8%;
  background: radial-gradient(ellipse at 48% 42%, #deedff66 0, #c0d4f033 32%, #a6c7f000 66%);
  z-index: -1;
}
.sculpture-canvas,
.sculpture-fallback {
  position: absolute;
  width: 100%;
  height: 100%;
  inset: 0;
}
.sculpture-canvas {
  opacity: 0;
  transition: opacity 700ms ease;
}
.is-ready .sculpture-canvas {
  opacity: 1;
}
.sculpture-fallback {
  transition: opacity 500ms ease;
}
.is-ready .sculpture-fallback {
  opacity: 0;
}
@media (max-width: 700px) {
  .care-sculpture {
    min-height: 290px;
  }
  .sculpture-aura {
    inset: 0 -20%;
  }
}
@media (prefers-reduced-motion: reduce) {
  .sculpture-canvas,
  .sculpture-fallback {
    transition: none;
  }
}
</style>
