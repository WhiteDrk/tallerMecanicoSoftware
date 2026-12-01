const root = '/api/v1/orders'

async function request(path, { method = 'GET', data, download = false } = {}) {
  const token = sessionStorage.getItem('accessToken')
  const headers = token ? { Authorization: `Bearer ${token}` } : {}
  let body = data
  if (data && !(data instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(data)
  }
  const response = await fetch(root + path, { method, headers, body, cache: 'no-store' })
  if (response.ok) return download ? response.blob() : response.json()
  const error = await response.json().catch(() => ({}))
  const fallback = { 400: 'Revisa los datos de la solicitud.', 401: 'Tu sesión expiró.', 403: 'No tienes permiso para esta operación.', 404: 'El registro no está disponible en este taller.', 413: 'El archivo supera el tamaño permitido.' }
  throw Object.assign(new Error(error.message || fallback[response.status] || 'No se pudo completar la operación.'), { status: response.status })
}

const orderPath = (workshop, id, suffix = '') => `/${workshop}/${id}${suffix}`
export const repairOrderApi = {
  workshops: () => request('/workshops'),
  list: (workshop, page) => request(`/${workshop}?page=${page}`),
  vehicle: (workshop, criterion, value) => request(`/${workshop}/vehicles?${new URLSearchParams({ criterion, value })}`),
  technicians: workshop => request(`/${workshop}/technicians`),
  detail: (workshop, id) => request(orderPath(workshop, id)),
  open: (workshop, data) => request(`/${workshop}`, { method: 'POST', data }),
  correct: (workshop, id, data) => request(orderPath(workshop, id, '/intake'), { method: 'PUT', data }),
  assign: (workshop, id, data) => request(orderPath(workshop, id, '/responsible'), { method: 'PUT', data }),
  handoff: (workshop, id, data) => request(orderPath(workshop, id, '/handoff'), { method: 'POST', data }),
  quote: (workshop, id, data) => request(orderPath(workshop, id, '/quote'), { method: 'POST', data }),
  photo(workshop, id, file) {
    const data = new FormData()
    data.append('photo', file)
    return request(orderPath(workshop, id, '/photos'), { method: 'POST', data })
  },
  download: (workshop, id, suffix) => request(orderPath(workshop, id, suffix), { download: true })
}
