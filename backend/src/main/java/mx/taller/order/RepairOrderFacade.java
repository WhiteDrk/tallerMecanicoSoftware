package mx.taller.order;

import static mx.taller.order.RepairOrderData.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import mx.taller.audit.AuditService;
import mx.taller.auth.ConflictException;
import mx.taller.identity.AppUser;
import mx.taller.identity.AppUserRepository;
import mx.taller.identity.RoleCode;
import mx.taller.vehicle.Vehicle;
import mx.taller.vehicle.VehicleRepository;
import mx.taller.workshop.Workshop;
import mx.taller.workshop.WorkshopAuthorizationException;
import mx.taller.workshop.WorkshopRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

@Service
public class RepairOrderFacade {
  private final RepairOrderRepository orders;
  private final VehicleRepository vehicles;
  private final WorkshopRepository workshops;
  private final AppUserRepository users;
  private final AuditService audit;

  RepairOrderFacade(RepairOrderRepository orders, VehicleRepository vehicles, WorkshopRepository workshops,
                    AppUserRepository users, AuditService audit) {
    this.orders = orders;
    this.vehicles = vehicles;
    this.workshops = workshops;
    this.users = users;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public List<Option> available(String actorId) {
    return scope(actor(actorId)).stream().map(w -> new Option(w.getId(), w.getName())).toList();
  }

  @Transactional(readOnly = true)
  public Page list(UUID workshop, int page, String actorId) {
    AppUser actor = actor(actorId);
    requireWorkshop(actor, workshop);
    return orders.list(workshop, assignedScope(actor), page);
  }

  @Transactional(readOnly = true)
  public VehicleOption lookup(UUID workshop, String criterion, String value, String actorId) {
    AppUser actor = actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.RECEPCIONISTA, RoleCode.SECRETARIA);
    requireWorkshop(actor, workshop);
    List<UUID> scope = List.of(workshop);
    String clean = value.strip().toUpperCase(Locale.ROOT);
    Vehicle vehicle = (switch (criterion) {
      case "VIN" -> vehicles.findByVinAndClientWorkshopIdIn(clean, scope);
      case "PLATE" -> vehicles.findByPlateNormalizedAndClientWorkshopIdIn(clean.replaceAll("\\s+", ""), scope);
      case "ID" -> vehicles.findByIdAndClientWorkshopIdIn(vehicleId(clean), scope);
      default -> throw invalid("Selecciona VIN, placa o ID");
    }).orElseThrow(RepairOrderFacade::missing);
    requireActive(vehicle);
    return new VehicleOption(vehicle.getId(), vehicle.getVin(), vehicle.getPlate(), label(vehicle),
      vehicle.getClient().getId(), vehicle.getClient().getFullName());
  }

  @Transactional
  public Detail open(UUID workshop, Open input, String actorId, String ip) {
    AppUser actor = actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.RECEPCIONISTA, RoleCode.SECRETARIA);
    Workshop location = requireWorkshop(actor, workshop);
    if (!location.isActive()) throw new ConflictException("El taller está inactivo");
    Vehicle vehicle = vehicles.findByIdAndClientWorkshopIdIn(input.vehicleId(), List.of(workshop))
      .orElseThrow(RepairOrderFacade::missing);
    var client = vehicle.getClient();
    if (!client.getId().equals(input.clientId())) throw invalid("El vehículo no está vinculado al cliente indicado");
    requireActive(vehicle);
    UUID id = UUID.randomUUID();
    orders.insert(id, workshop, client.getId(), vehicle.getId(), client.getFullName(), client.getEmail(),
      location.getName(), vehicle.getVin(), vehicle.getPlate(), label(vehicle), input.intake(), actor.getId());
    Detail order = read(actor, workshop, id, false);
    record(actor, order, "REPAIR_ORDER_OPENED", ip, Map.of("workshopId", workshop, "folio", order.folio()));
    return order;
  }

  @Transactional(readOnly = true)
  public Detail detail(UUID workshop, UUID id, String actorId) {
    return orders.attachDocuments(read(actor(actorId), workshop, id, false));
  }

  @Transactional
  public Detail correct(UUID workshop, UUID id, Correction input, String actorId, String ip) {
    AppUser actor = actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.RECEPCIONISTA, RoleCode.SECRETARIA);
    Detail before = read(actor, workshop, id, true);
    requireState(before, input.revision(), "RECEPCION");
    orders.correct(id, input.intake());
    Detail after = read(actor, workshop, id, false);
    record(actor, after, "REPAIR_ORDER_CORRECTED", ip, Map.of("before", before.intake(), "after", after.intake()));
    return orders.attachDocuments(after);
  }

  @Transactional(readOnly = true)
  public List<Option> technicians(UUID workshop, String actorId) {
    requireWorkshop(actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.MANAGER), workshop);
    return orders.technicians(workshop);
  }

  @Transactional
  public Detail assign(UUID workshop, UUID id, Assignment input, String actorId, String ip) {
    AppUser actor = actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.MANAGER);
    Detail before = read(actor, workshop, id, true);
    requireState(before, input.revision(), "RECEPCION");
    Option technician = requireTechnician(workshop, input.responsibleId());
    orders.assign(id, technician);
    record(actor, before, "REPAIR_ORDER_ASSIGNED", ip, Map.of("responsibleId", technician.id(),
      "previousResponsibleId", before.responsibleId() == null ? "" : before.responsibleId().toString()));
    return orders.attachDocuments(read(actor, workshop, id, false));
  }

  @Transactional
  public Detail handoff(UUID workshop, UUID id, Handoff input, String actorId, String ip) {
    AppUser actor = actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.MANAGER);
    Detail before = read(actor, workshop, id, true);
    requireState(before, input.revision(), "RECEPCION");
    requireTechnician(workshop, before.responsibleId());
    orders.handoff(id, actor.getId());
    record(actor, before, "REPAIR_ORDER_HANDED_TO_DIAGNOSIS", ip, Map.of("from", "RECEPCION", "to", "DIAGNOSTICO",
      "responsibleId", before.responsibleId()));
    return orders.attachDocuments(read(actor, workshop, id, false));
  }

  @Transactional
  public Detail addPhoto(UUID workshop, UUID id, MultipartFile upload, String actorId, String ip) {
    AppUser actor = actor(actorId, RoleCode.ADMINISTRADOR, RoleCode.RECEPCIONISTA);
    Detail order = read(actor, workshop, id, true);
    Detail complete = orders.attachDocuments(order);
    if (complete.photos().size() >= 10) throw new ConflictException("La orden ya tiene 10 fotografías");
    Photo photo = RepairOrderPhoto.validate(upload);
    UUID photoId = UUID.randomUUID();
    orders.addPhoto(photoId, id, photo);
    record(actor, order, "REPAIR_ORDER_PHOTO_ADDED", ip, Map.of("photoId", photoId));
    return orders.attachDocuments(order);
  }

  @Transactional(readOnly = true)
  public Photo photo(UUID workshop, UUID id, UUID photoId, String actorId) {
    read(actor(actorId), workshop, id, false);
    return orders.photo(id, photoId).orElseThrow(RepairOrderFacade::missing);
  }

  @Transactional
  public Detail issueQuote(UUID workshop, UUID id, IssueQuote input, String actorId, String ip) {
    AppUser actor = actor(actorId, RoleCode.MECHANIC, RoleCode.MECHANIC_CHIEF);
    Detail order = read(actor, workshop, id, true);
    if (!actor.getId().equals(order.responsibleId())) throw missing();
    requireState(order, input.revision(), "DIAGNOSTICO");
    if (!input.estimatedExit().isAfter(order.receivedAt())
        || !input.estimatedExit().isAfter(java.time.Instant.now())
        || input.estimatedExit().isAfter(java.time.Instant.now().plus(365, java.time.temporal.ChronoUnit.DAYS)))
      throw invalid("La salida estimada debe ser futura, posterior al ingreso y dentro de los próximos 365 días");
    List<Line> lines = input.items().stream()
      .map(line -> new Line(line.type(), line.description().strip(), line.quantity(), line.unitPrice().setScale(2))).toList();
    BigDecimal total = lines.stream().map(line -> line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())))
      .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    orders.quote(id, actor.getId(), input, lines, total);
    Detail result = orders.attachDocuments(read(actor, workshop, id, false));
    record(actor, order, "REPAIR_QUOTE_ISSUED", ip, Map.of("folio", result.quote().folio(), "total", total));
    return result;
  }

  private Detail read(AppUser actor, UUID workshop, UUID id, boolean lock) {
    requireWorkshop(actor, workshop);
    return orders.find(id, workshop, assignedScope(actor), lock).orElseThrow(RepairOrderFacade::missing);
  }

  private Option requireTechnician(UUID workshop, UUID technician) {
    return orders.technicians(workshop).stream().filter(option -> option.id().equals(technician)).findFirst()
      .orElseThrow(() -> new ConflictException("Asigna un técnico habilitado del taller antes de continuar"));
  }

  private List<Workshop> scope(AppUser actor) {
    if (has(actor, RoleCode.ADMINISTRADOR)) return workshops.findAllByOrderByNameAsc();
    return workshops.findActiveAccessibleByUserId(actor.getId());
  }

  private Workshop requireWorkshop(AppUser actor, UUID workshop) {
    return scope(actor).stream().filter(w -> w.getId().equals(workshop)).findFirst()
      .orElseThrow(RepairOrderFacade::missing);
  }

  private AppUser actor(String id, RoleCode... allowed) {
    AppUser actor = users.findById(UUID.fromString(id)).filter(AppUser::isEnabled)
      .orElseThrow(() -> new WorkshopAuthorizationException("Usuario sin acceso a órdenes"));
    boolean permitted = allowed.length == 0
      ? has(actor, RoleCode.ADMINISTRADOR, RoleCode.RECEPCIONISTA, RoleCode.SECRETARIA, RoleCode.MANAGER,
            RoleCode.MECHANIC, RoleCode.MECHANIC_CHIEF)
      : has(actor, allowed);
    if (!permitted) throw new WorkshopAuthorizationException("Usuario sin permiso para esta operación");
    return actor;
  }

  private static boolean has(AppUser actor, RoleCode... roles) {
    return actor.getRoles().stream().anyMatch(role -> List.of(roles).contains(role.getCode()));
  }

  private static UUID assignedScope(AppUser actor) {
    return has(actor, RoleCode.ADMINISTRADOR, RoleCode.RECEPCIONISTA, RoleCode.SECRETARIA, RoleCode.MANAGER)
      ? null : actor.getId();
  }

  private static void requireState(Detail order, long revision, String state) {
    if (order.revision() != revision) throw new ConflictException("La orden cambió. Vuelve a abrirla para continuar");
    if (!state.equals(order.state())) throw new ConflictException("La orden no está en la etapa requerida");
  }

  private static void requireActive(Vehicle vehicle) {
    if (!vehicle.getClient().hasStatus("ACTIVO") || !"ACTIVO".equals(vehicle.getStatus().getValue()))
      throw new ConflictException("El cliente y el vehículo deben estar activos");
  }

  private void record(AppUser actor, Detail order, String event, String ip, Map<String, ?> data) {
    audit.record(actor, event, "REPAIR_ORDER", order.id().toString(), ip, orders.write(data));
  }

  private static String label(Vehicle vehicle) {
    return vehicle.getModel().getBrand().getName() + " " + vehicle.getModel().getName() + " " + vehicle.getYear();
  }

  private static UUID vehicleId(String id) {
    if (!id.matches("[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}"))
      throw invalid("Captura el ID completo del vehículo");
    return UUID.fromString(id);
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró el registro en el taller autorizado");
  }

  static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
