<script setup>
import { computed, onMounted, ref } from 'vue'
import Dialog from 'primevue/dialog'
import { repairOrderApi as api } from '../services/repairOrderApi'

const props = defineProps({ roles: { type: Array, required: true } })
const has = (...roles) => roles.some(role => props.roles.includes(role))
const canIntake = computed(() => has('ADMINISTRADOR', 'RECEPCIONISTA', 'SECRETARIA'))
const canPhoto = computed(() => has('ADMINISTRADOR', 'RECEPCIONISTA'))
const canAssign = computed(() => has('ADMINISTRADOR', 'MANAGER'))
const canQuote = computed(() => has('MECHANIC', 'MECHANIC_CHIEF'))
const labels = { RECEPCION: 'Recepción', DIAGNOSTICO: 'Diagnóstico', COTIZADA: 'Cotizada' }
const date = value => value ? new Date(value).toLocaleString('es-MX') : '—'
const money = value => new Intl.NumberFormat('es-MX', { style: 'currency', currency: 'MXN' }).format(value)
const workshops = ref([]), workshop = ref(''), rows = ref([]), page = ref(0), next = ref(false)
const busy = ref(false), error = ref(''), notice = ref('')
const opening = ref(false), selected = ref(null), technicians = ref([])
const criterion = ref('VIN'), vehicleValue = ref(''), vehicle = ref(null)
const notes = ref(''), mileage = ref(''), responsible = ref(''), photo = ref(null), photoInput = ref(null)
const diagnosis = ref(''), items = ref([])
const technical = ref(emptyTechnical())
const costTypes = { REFACCION: 'Refacción', MANO_DE_OBRA: 'Mano de obra', OTRO: 'Otro' }
const confirmingHandoff = ref(false)
const activeDialog = computed(() => opening.value || !!selected.value)
const inReception = computed(() => selected.value?.state === 'RECEPCION')

function emptyTechnical() {
  return { serviceType: '', estimatedExit: '', specifications: '', vehicleCondition: '', actionsPerformed: '' }
}
function emptyLine() { return { type: 'REFACCION', description: '', quantity: 1, unitPrice: '' } }

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try { await action() }
  catch (e) {
    error.value = e.message
    if (e.status === 409 && selected.value) {
      try { applyDetail(await api.detail(workshop.value, selected.value.id)) }
      catch { /* Keep the original conflict visible. */ }
    }
  } finally { busy.value = false }
}

async function load(index = 0) {
  if (!workshop.value) return
  const result = await api.list(workshop.value, index)
  rows.value = result.content
  next.value = result.hasNext
  page.value = index
}

function changeWorkshop() {
  rows.value = []
  page.value = 0
  next.value = false
  run(() => load())
}

onMounted(() => run(async () => {
  workshops.value = await api.workshops()
  workshop.value = workshops.value[0]?.id || ''
  await load()
}))

function close() {
  if (busy.value) return
  opening.value = false
  selected.value = null
  error.value = ''
  notice.value = ''
}

function start() {
  opening.value = true
  vehicle.value = null
  criterion.value = 'VIN'
  vehicleValue.value = ''
  notes.value = ''
  mileage.value = ''
  error.value = ''
  notice.value = ''
}

function applyDetail(detail) {
  selected.value = detail
  notes.value = detail.intake.notes
  mileage.value = detail.intake.mileage ?? ''
  responsible.value = detail.responsibleId || ''
  confirmingHandoff.value = false
}

function show(id) {
  return run(async () => {
    applyDetail(await api.detail(workshop.value, id))
    photo.value = null
    diagnosis.value = ''
    technical.value = emptyTechnical()
    items.value = [emptyLine()]
    technicians.value = canAssign.value && inReception.value ? await api.technicians(workshop.value) : []
  })
}

function intake() {
  if (!notes.value.trim()) throw new Error('Describe las condiciones de ingreso.')
  return { notes: notes.value.trim(), mileage: mileage.value === '' || mileage.value == null ? null : Number(mileage.value) }
}

function findVehicle() {
  return run(async () => {
    vehicle.value = null
    vehicle.value = await api.vehicle(workshop.value, criterion.value, vehicleValue.value.trim())
  })
}

function open() {
  return run(async () => {
    if (!vehicle.value) throw new Error('Consulta y verifica primero el vehículo.')
    const record = await api.open(workshop.value, { clientId: vehicle.value.clientId, vehicleId: vehicle.value.id, intake: intake() })
    opening.value = false
    applyDetail(record)
    photo.value = null
    notice.value = `Orden ${record.folio} registrada.`
    technicians.value = canAssign.value ? await api.technicians(workshop.value) : []
    await load()
  })
}

function changeOrder(operation, data, success) {
  return run(async () => {
    const order = selected.value
    applyDetail(await operation(workshop.value, order.id, { revision: order.revision, ...data() }))
    notice.value = success
    await load(page.value)
  })
}

function sendPhoto() {
  return run(async () => {
    if (!photo.value || photo.value.size > 7 * 1024 * 1024 || !['image/jpeg', 'image/png'].includes(photo.value.type))
      throw new Error('Elige un JPEG o PNG de hasta 7 MiB.')
    const detail = await api.photo(workshop.value, selected.value.id, photo.value)
    selected.value = detail
    photo.value = null
    if (photoInput.value) photoInput.value.value = ''
    notice.value = 'Fotografía adjuntada.'
  })
}

function issue() {
  return changeOrder(api.quote, () => {
    const exit = new Date(technical.value.estimatedExit)
    if (!Number.isFinite(exit.getTime()) || exit <= new Date() || exit <= new Date(selected.value.receivedAt))
      throw new Error('Elige una salida estimada posterior al ingreso y a la hora actual.')
    return { ...technical.value, estimatedExit: exit.toISOString(), diagnosis: diagnosis.value.trim(),
      items: items.value.map(({ type, description, quantity, unitPrice }) => ({ type, description: description.trim(), quantity: Number(quantity), unitPrice: String(unitPrice) })) }
  }, 'Cotización emitida.')
}

function download(suffix, filename) {
  return run(async () => {
    const blob = await api.download(workshop.value, selected.value.id, suffix)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = filename || (blob.type === 'image/png' ? 'evidencia.png' : 'evidencia.jpg')
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  })
}
</script>

<template>
  <section class="orders-panel p-5 sm:p-7">
    <header class="flex flex-wrap items-end justify-between gap-4 mb-5">
      <div><h1 class="text-2xl font-bold">Órdenes de reparación</h1><p class="text-slate-600">Recepción, diagnóstico y cotización.</p></div>
      <button v-if="canIntake && workshop" class="primary" :disabled="busy" @click="start">Registrar recepción</button>
    </header>
    <label class="field max-w-sm">Taller
      <select v-model="workshop" :disabled="busy || activeDialog" @change="changeWorkshop">
        <option value="" disabled>Selecciona un taller</option>
        <option v-for="item in workshops" :key="item.id" :value="item.id">{{ item.name }}</option>
      </select>
    </label>
    <p v-if="error && !activeDialog" class="text-rose-700 mt-3" role="alert">{{ error }}</p>
    <p v-if="!workshop && !busy" class="mt-4">No hay talleres disponibles para tu cuenta.</p>
    <div v-if="workshop" class="table-scroll mt-4">
      <table class="orders-table">
        <thead><tr><th>Folio / ingreso</th><th>Cliente / vehículo</th><th>Etapa / responsable</th><th>Acciones</th></tr></thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td><b>{{ row.folio }}</b><small>{{ date(row.receivedAt) }}</small></td>
            <td><b>{{ row.customer }}</b><small>{{ row.vehicle }} · {{ row.plate }}</small></td>
            <td>{{ labels[row.state] }}<small>{{ row.responsible || 'Sin asignar' }}</small></td>
            <td><button class="secondary" :disabled="busy" :aria-label="`Abrir ${row.folio}`" @click="show(row.id)">Abrir</button></td>
          </tr>
          <tr v-if="!rows.length"><td colspan="4">{{ busy ? 'Cargando órdenes…' : 'Sin órdenes para este taller.' }}</td></tr>
        </tbody>
      </table>
    </div>
    <nav v-if="workshop" class="flex flex-wrap items-center gap-3 mt-4" aria-label="Páginas de órdenes">
      <button class="secondary" :disabled="busy || page === 0" @click="run(() => load(page - 1))">Anterior</button>
      <span>Página {{ page + 1 }}</span>
      <button class="secondary" :disabled="busy || !next" @click="run(() => load(page + 1))">Siguiente</button>
    </nav>
  </section>

  <Dialog v-if="activeDialog" :visible="true" modal :closable="!busy" :close-on-escape="!busy"
    :header="opening ? 'Registrar recepción' : selected.folio" :style="{ width: 'min(96vw, 790px)' }"
    @update:visible="visible => { if (!visible) close() }">
    <p v-if="error" class="mb-3 rounded bg-rose-50 p-3 text-rose-800" role="alert">{{ error }}</p>
    <p v-if="notice" class="mb-3 rounded bg-emerald-50 p-3 text-emerald-800" role="status">{{ notice }}</p>
    <fieldset :disabled="busy" class="space-y-5">
      <template v-if="opening">
        <form class="grid gap-3 sm:grid-cols-[auto_1fr_auto] sm:items-end" @submit.prevent="findVehicle">
          <label class="field">Buscar por<select v-model="criterion" @change="vehicle = null"><option>VIN</option><option value="PLATE">Placa</option><option>ID</option></select></label>
          <label class="field">Identificador<input v-model="vehicleValue" required maxlength="64" @input="vehicle = null" /></label>
          <button class="secondary">Consultar</button>
        </form>
        <p v-if="vehicle" class="rounded bg-slate-50 p-3"><b>{{ vehicle.customer }}</b> · {{ vehicle.label }} · {{ vehicle.plate }}<br />VIN {{ vehicle.vin }}</p>
      </template>
      <template v-else>
        <dl class="grid gap-3 rounded bg-slate-50 p-4 sm:grid-cols-2">
          <div><dt>Cliente</dt><dd>{{ selected.customer }}</dd></div>
          <div><dt>Vehículo al ingreso</dt><dd>{{ selected.vehicle }} · {{ selected.plate }}</dd><dd>VIN {{ selected.vin }}</dd></div>
          <div><dt>Taller / ingreso</dt><dd>{{ selected.workshop }} · {{ date(selected.receivedAt) }}</dd></div>
          <div><dt>Etapa</dt><dd>{{ labels[selected.state] }}</dd></div>
          <div><dt>Responsable</dt><dd>{{ selected.responsible || 'Sin asignar' }}</dd></div>
          <div><dt>Entrega interna</dt><dd>{{ date(selected.handedAt) }}</dd></div>
        </dl>
        <div class="flex flex-wrap gap-2">
          <button class="secondary" @click="download('/receipt.pdf', selected.folio + '-ingreso.pdf')">Comprobante PDF</button>
          <button v-if="selected.quote" class="primary" @click="download('/quote.pdf', selected.quote.folio + '.pdf')">Cotización PDF</button>
        </div>
      </template>

      <form v-if="opening || (inReception && canIntake)" class="space-y-3"
        @submit.prevent="opening ? open() : changeOrder(api.correct, () => ({ intake: intake() }), 'Datos de ingreso guardados.')">
        <label class="field">Datos de ingreso<textarea v-model="notes" required maxlength="2000" rows="3" placeholder="Motivo de ingreso y condiciones del vehículo" /></label>
        <label class="field max-w-xs">Kilometraje de ingreso<input v-model="mileage" type="number" min="0" max="99999999" step="1" /></label>
        <button class="primary" :disabled="opening && !vehicle">{{ opening ? 'Generar orden' : 'Guardar corrección' }}</button>
      </form>
      <section v-else><h3 class="font-semibold">Datos de ingreso</h3><p class="whitespace-pre-wrap break-words">{{ selected.intake.notes }}</p><p>Kilometraje: {{ selected.intake.mileage ?? 'Sin captura' }}</p></section>

      <section v-if="selected" class="space-y-2">
        <h3 class="font-semibold">Evidencia fotográfica</h3>
        <p v-if="!selected.photos.length">Sin fotografías adjuntas.</p>
        <button v-for="(id, index) in selected.photos" :key="id" class="secondary mr-2" @click="download('/photos/' + id)">Descargar foto {{ index + 1 }}</button>
        <form v-if="canPhoto && selected.photos.length < 10" class="space-y-2" @submit.prevent="sendPhoto">
          <label class="field">Foto JPEG o PNG · máximo 7 MiB<input ref="photoInput" type="file" accept="image/jpeg,image/png" required @change="photo = $event.target.files[0]" /></label>
          <button class="secondary">Adjuntar foto</button>
        </form>
      </section>

      <section v-if="inReception && canAssign" class="space-y-3">
        <form class="space-y-2" @submit.prevent="changeOrder(api.assign, () => ({ responsibleId: responsible }), 'Responsable asignado.')">
          <label class="field">Responsable de diagnóstico<select v-model="responsible" required><option value="">Selecciona un técnico</option><option v-for="person in technicians" :key="person.id" :value="person.id">{{ person.name }}</option></select></label>
          <p v-if="!technicians.length">El taller no tiene técnicos habilitados con asignación vigente.</p>
          <button class="secondary" :disabled="!responsible">Asignar responsable</button>
        </form>
        <button v-if="selected.responsibleId && !confirmingHandoff" class="primary" @click="confirmingHandoff = true">Entregar a diagnóstico</button>
        <div v-if="confirmingHandoff" class="rounded bg-amber-50 p-3">
          <p>Confirma la entrega a {{ selected.responsible }}. Se cerrará la corrección del ingreso.</p>
          <button class="primary mt-2 mr-2" @click="changeOrder(api.handoff, () => ({}), 'Entrega interna registrada.')">Confirmar entrega</button>
          <button class="secondary mt-2" @click="confirmingHandoff = false">Cancelar</button>
        </div>
      </section>

      <form v-if="selected?.state === 'DIAGNOSTICO' && canQuote && items.length" class="space-y-3" @submit.prevent="issue">
        <h3 class="font-semibold">Emitir cotización</h3>
        <div class="grid gap-3 sm:grid-cols-2">
          <label class="field">Tipo de servicio<input v-model="technical.serviceType" required maxlength="100" /></label>
          <label class="field">Salida estimada · hora local de tu dispositivo<input v-model="technical.estimatedExit" type="datetime-local" required /></label>
        </div>
        <p>Responsable de revisión y seguimiento: {{ selected.responsible }}</p>
        <label class="field">Informe del estado del vehículo<textarea v-model="technical.vehicleCondition" required maxlength="2000" rows="3" /></label>
        <label class="field">Diagnóstico técnico<textarea v-model="diagnosis" required maxlength="2000" rows="3" /></label>
        <label class="field">Especificaciones<textarea v-model="technical.specifications" required maxlength="2000" rows="3" /></label>
        <label class="field">Acciones realizadas<textarea v-model="technical.actionsPerformed" required maxlength="2000" rows="3" /></label>
        <div v-for="(item, index) in items" :key="index" class="grid gap-2 rounded border border-slate-200 p-3 sm:grid-cols-[2fr_1fr_1fr_auto] sm:items-end">
          <label class="field sm:col-span-4">Tipo de partida<select v-model="item.type"><option v-for="(label, type) in costTypes" :key="type" :value="type">{{ label }}</option></select></label>
          <label class="field">Concepto {{ index + 1 }}<input v-model="item.description" required maxlength="160" /></label>
          <label class="field">Cantidad<input v-model="item.quantity" required type="number" min="1" max="10000" step="1" /></label>
          <label class="field">Precio unitario MXN<input v-model="item.unitPrice" required type="number" min="0.01" max="9999999.99" step="0.01" /></label>
          <button type="button" class="secondary" :disabled="items.length === 1" @click="items.splice(index, 1)">Quitar</button>
        </div>
        <button type="button" class="secondary mr-2" :disabled="items.length >= 25" @click="items.push(emptyLine())">Agregar partida</button>
        <button class="primary">Emitir cotización</button>
      </form>
      <section v-if="selected?.quote" class="space-y-2">
        <h3 class="font-semibold">Cotización {{ selected.quote.folio }}</h3>
        <dl class="grid gap-3 sm:grid-cols-2">
          <div><dt>Tipo de servicio</dt><dd>{{ selected.quote.serviceType }}</dd></div>
          <div><dt>Salida estimada</dt><dd>{{ date(selected.quote.estimatedExit) }}</dd></div>
          <div><dt>Revisión y seguimiento</dt><dd>{{ selected.quote.reviewer }}</dd></div>
          <div><dt>Estado del vehículo</dt><dd class="whitespace-pre-wrap">{{ selected.quote.vehicleCondition }}</dd></div>
          <div><dt>Diagnóstico</dt><dd class="whitespace-pre-wrap">{{ selected.quote.diagnosis }}</dd></div>
          <div><dt>Especificaciones</dt><dd class="whitespace-pre-wrap">{{ selected.quote.specifications }}</dd></div>
          <div><dt>Acciones realizadas</dt><dd class="whitespace-pre-wrap">{{ selected.quote.actionsPerformed }}</dd></div>
        </dl>
        <ul><li v-for="(item, index) in selected.quote.items" :key="index">{{ costTypes[item.type] }} · {{ item.quantity }} × {{ item.description }} · {{ money(item.unitPrice) }} por unidad</li></ul>
        <p class="font-semibold">Total {{ money(selected.quote.total) }} MXN</p>
      </section>
      <button class="secondary" @click="close">Cerrar</button>
    </fieldset>
  </Dialog>
</template>

<style scoped>
.field { display: block; color: #334155; font-size: .85rem; font-weight: 600; min-width: 0; }
.field :is(input, select, textarea) { display: block; width: 100%; margin-top: .35rem; border: 1px solid #bfcfcc; border-radius: .55rem; padding: .65rem; background: white; color: #172b2d; }
.primary, .secondary { border-radius: .55rem; padding: .65rem .9rem; font-weight: 600; }
.primary { background: #0f766e; color: white; }
.secondary { border: 1px solid #bfcfcc; color: #174640; background: white; }
:is(button, fieldset):disabled { opacity: .6; }
dt { color: #475569; font-size: .82rem; }
dd { font-weight: 600; overflow-wrap: anywhere; }
</style>
