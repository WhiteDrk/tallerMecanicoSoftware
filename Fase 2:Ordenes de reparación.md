# Fase 2 · Órdenes de reparación

## SPEC del caso 2.1

| Requisito | Criterio de aceptación |
| --- | --- |
| OT-01 Recepción | Genera folio único y vincula cliente y vehículo activos del mismo taller. Congela los datos de identificación usados al ingreso. |
| OT-02 Consulta y corrección | Listado paginado por taller y ficha por ID. Secretaría, Recepción y Administración corrigen el ingreso mientras esté en RECEPCION. |
| OT-03 Evidencia | Recepción y Administración adjuntan JPEG/PNG de hasta 7 MiB. La lectura requiere acceso a la orden. |
| OT-04 Responsable y entrega | Gerencia y Administración asignan a un técnico habilitado del taller y registran la entrega a DIAGNOSTICO. |
| OT-05 Cotización | El técnico asignado captura tipo de servicio, salida estimada, especificaciones, informe de estado, diagnóstico y acciones realizadas. Se separan refacciones y mano de obra. Cada partida tiene cantidad y precio en MXN. El servidor calcula el total y emite la cotización vinculada. |
| OT-06 Documentos | Personal autorizado descarga un comprobante de ingreso dirigido al cliente y el PDF de cotización. |
| OT-07 Integridad | Roles y alcance se verifican en backend. Mutaciones y auditoría comparten transacción. Correcciones sobre versiones antiguas devuelven 409. |

Roles existentes: MANAGER representa al asesor de servicio. MECHANIC y MECHANIC_CHIEF pueden ser responsables de diagnóstico y solo consultan sus asignaciones. ADMINISTRADOR puede consultar todas las órdenes y operar recepción y entrega. El flujo termina en COTIZADA. El comprobante se entrega por descarga operativa. El cliente y el vehículo son referencias de negocio.

Arquitectura Vue → servicio REST → Controller → Facade → Repository → MySQL. La cotización inicial queda emitida como un documento de alcance cerrado. El técnico asignado figura como responsable de revisión y seguimiento. La entrada se toma del registro de recepción y la salida cotizada es una estimación posterior al ingreso. Correspondencia de guías: orquestador, backend REST, frontend, documentación y seguridad v1.0.0.

## Operación y permisos

| Paso | Quién | Resultado |
| --- | --- | --- |
| Registrar recepción | Administración, Secretaría y Recepción | Selección por VIN, placa o ID. Se muestran el cliente vinculado y el vehículo para su verificación antes de generar el folio. |
| Corregir recepción | Administración, Secretaría y Recepción | Actualiza observaciones y kilometraje hasta la entrega a diagnóstico. |
| Adjuntar evidencia | Administración y Recepción | Hasta 10 imágenes JPEG/PNG por orden. Se validan formato real, tamaño y dimensiones y se recodifican para eliminar metadatos. |
| Asignar y confirmar entrega interna | Administración y Gerencia | Responsable habilitado con rol técnico y asignación al taller. Quedan registrados actor, técnico y hora de entrega interna. |
| Emitir cotización | Técnico asignado | Captura informe del estado, diagnóstico, especificaciones y acciones realizadas. Cada partida indica tipo, descripción, cantidad y precio. El total es la suma en MXN. |
| Consultar y descargar | Administración y personal autorizado | Comprobante de recepción y cotización técnica en PDF dirigidos al cliente. Administración puede consultar órdenes de todos los talleres. Los demás usuarios requieren asignación al taller. El técnico solo consulta sus órdenes. |

Entra en **Órdenes**, elige el taller y selecciona **Registrar recepción**. El asesor abre el folio, asigna al técnico y confirma la entrega a diagnóstico. El técnico ingresa con su propia cuenta, abre la orden y emite la cotización. El botón **Cotización PDF** aparece al emitirla. La salida estimada se captura en la hora local del dispositivo y el PDF la presenta en la zona de Ciudad de México.

## Código y persistencia

| Componente | Responsabilidad |
| --- | --- |
| `frontend/src/components/RepairOrdersView.vue`, `frontend/src/services/repairOrderApi.js` y `frontend/src/App.vue` | Lista 10 órdenes por página. Integra formularios, controles por rol, confirmación interna y descargas autenticadas. |
| `backend/src/main/java/mx/taller/order/RepairOrderController.java` y `RepairOrderData.java` | Contratos REST, validación y descargas con no-store. |
| `RepairOrderFacade.java` y `RepairOrderRepository.java` | Aislamiento por taller, folios, transiciones, revisiones y auditoría. Escrituras parametrizadas mediante JdbcTemplate dentro de la transacción Spring. |
| `RepairOrderPhoto.java` y `RepairOrderPdf.java` | Validación y recodificación de fotos y generación de PDFs con PDFBox. |
| `SecurityConfig.java` | Acceso por rol y método. La fachada verifica además rol vigente, cuenta habilitada y objeto autorizado. |
| `V18__repair_orders.sql` | Crea repair_orders, repair_order_photos y repair_order_quotes. El cliente y el vehículo se vinculan por FK. Nombre, correo, VIN, placa y descripción del vehículo se guardan como copia de ingreso. |
| `RepairOrderMySqlTest.java` | Flujo con MySQL desechable, control de acceso, fotos, versiones, PDF, auditoría y conservación de la placa de ingreso. |

La API usa `/api/v1/orders`. Los subrecursos `/{taller}/{orden}/intake`, `/responsible`, `/handoff`, `/photos` y `/quote` corresponden a los pasos de operación. Los PDF se descargan en `/receipt.pdf` y `/quote.pdf` debajo de la orden. Un bloqueo de fila serializa la escritura y la revisión detecta correcciones o decisiones obsoletas. Cada cambio exitoso crea un evento en audit_events en la misma transacción.

## Elementos para completar el ciclo de orden y cotización

| Elemento pendiente | Motivo |
| --- | --- |
| Vigencia, aceptación y control de versiones | Registrar vencimiento, aprobación o rechazo del cliente, cambios de alcance y reemisión con trazabilidad. |
| Desglose comercial | Definir tratamiento de impuestos, descuentos, anticipos, condiciones de pago y garantía. En 2.1 el total corresponde a las partidas capturadas en MXN. |
| Catálogo de refacciones | Identificar por código, unidad, marca y disponibilidad. En 2.1 las partidas son descripciones clasificadas como refacción, mano de obra u otro. |
| Reparación, control de calidad y salida real | Registrar trabajos efectivamente ejecutados, revisión final, fecha/hora real de salida, persona receptora y conformidad. El comprobante actual es de recepción y el PDF de cotización incluye el informe técnico previo a la reparación. |
| Entrega al cliente | Registrar el canal, fecha y evidencia de entrega o habilitar acceso autenticado para el cliente a sus propios documentos. En 2.1 el personal descarga el PDF para entregarlo. |
| Seguimiento de operación | Definir cambios de responsable posteriores a diagnóstico, aviso de demoras, cancelación, reapertura y cierre según reglas del taller. |

GitHub parte de una versión que aún no tenía el módulo de vehículos. La rama de integración incorpora los componentes necesarios de identidad, clientes, estatus, talleres y vehículos, junto con las migraciones V9–V16. La numeración salta V17 porque pertenece al módulo local de reportes de pruebas.

## Validación y estado al 1 de diciembre de 2026

| Fase | Estado | Evidencia |
| --- | --- | --- |
| Análisis y diseño | Completados | Contratos, roles, estados y criterios OT-01 a OT-07 documentados. |
| Desarrollo | Completado | Recepción, evidencia, asignación, entrega interna y cotización. |
| Validación backend | Aprobada | 95 pruebas existentes y un caso integrado nuevo. Se omitieron 5 casos MySQL del módulo de vehículos, que requieren otra base. |
| Validación del conjunto GitHub | Aprobada | Maven con MySQL 8.4 vacío y V18, y compilación Vue del conjunto de publicación. |
| Validación visual | Pendiente | El frontend compiló. No se ejecutó el recorrido visual de esta fase en navegador. |
| Entrega | Rama de revisión | Los cambios quedan listos para revisión mediante una solicitud de integración. |

El caso integrado verificó el vínculo cliente–vehículo, folio, roles, acceso ajeno, corrección y conflicto de revisión, rechazo de una imagen inválida, foto protegida, asignación, entrega interna, emisión única y descarga de ambos PDF. Verificó los seis eventos de auditoría y que la placa histórica sigue apareciendo en la cotización tras cambiar la ficha vigente.

Para repetir la prueba, prepara un MySQL desechable en localhost con base taller_orders_qa, configura QA_ORDERS_URL, QA_ORDERS_USER y QA_ORDERS_PASSWORD, y ejecuta `mvn -f backend/pom.xml -Dtest=RepairOrderMySqlTest test`. La prueba crea datos ficticios y conserva su evidencia en esa base desechable. Compila la interfaz con `npm --prefix frontend run build`.
