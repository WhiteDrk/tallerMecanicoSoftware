package mx.taller.order;

import static mx.taller.order.RepairOrderData.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class RepairOrderRepository {
  private static final int PAGE_SIZE = 10;
  private static final String ORDER_COLUMNS = """
    BIN_TO_UUID(id) AS order_uuid, folio_number, BIN_TO_UUID(workshop_id) AS workshop_uuid,
    workshop_name, BIN_TO_UUID(client_id) AS client_uuid, client_name, client_email,
    BIN_TO_UUID(vehicle_id) AS vehicle_uuid, vin, plate, vehicle_label, intake, mileage,
    state, revision, received_at, BIN_TO_UUID(responsible_id) AS responsible_uuid,
    responsible_name, handed_at
    """;
  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  RepairOrderRepository(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  void insert(UUID id, UUID workshop, UUID client, UUID vehicle, String customer, String email,
              String workshopName, String vin, String plate, String vehicleLabel, Intake intake, UUID actor) {
    jdbc.update("""
      INSERT INTO repair_orders(id,workshop_id,client_id,vehicle_id,client_name,client_email,
        workshop_name,vin,plate,vehicle_label,intake,mileage,received_by)
      VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,?,?,?,?,?,?,UUID_TO_BIN(?))
      """, id.toString(), workshop.toString(), client.toString(), vehicle.toString(), customer, email,
      workshopName, vin, plate, vehicleLabel, intake.notes().strip(), intake.mileage(), actor.toString());
  }

  Page list(UUID workshop, UUID assignedTo, int page) {
    var rows = jdbc.query("""
      SELECT BIN_TO_UUID(id) AS order_uuid, folio_number, client_name, vehicle_label, plate,
        state,responsible_name,received_at FROM repair_orders
      WHERE workshop_id=UUID_TO_BIN(?) AND (? IS NULL OR responsible_id=UUID_TO_BIN(?))
      ORDER BY folio_number DESC LIMIT ? OFFSET ?
      """, (rs, index) -> new Summary(uuid(rs, "order_uuid"), folio(rs), rs.getString("client_name"),
        rs.getString("vehicle_label"), rs.getString("plate"), rs.getString("state"),
        rs.getString("responsible_name"), instant(rs, "received_at")), workshop.toString(),
      key(assignedTo), key(assignedTo), PAGE_SIZE + 1, (long) page * PAGE_SIZE);
    return new Page(rows.subList(0, Math.min(PAGE_SIZE, rows.size())), rows.size() > PAGE_SIZE);
  }

  Optional<Detail> find(UUID id, UUID workshop, UUID assignedTo, boolean lock) {
    return jdbc.query("SELECT " + ORDER_COLUMNS + """
      FROM repair_orders WHERE id=UUID_TO_BIN(?) AND workshop_id=UUID_TO_BIN(?)
        AND (? IS NULL OR responsible_id=UUID_TO_BIN(?))
      """ + (lock ? " FOR UPDATE" : ""), (rs, index) -> mapDetail(rs),
      id.toString(), workshop.toString(), key(assignedTo), key(assignedTo)).stream().findFirst();
  }

  Detail attachDocuments(Detail order) {
    List<UUID> photos = jdbc.query("""
      SELECT BIN_TO_UUID(id) AS photo_uuid FROM repair_order_photos
      WHERE order_id=UUID_TO_BIN(?) ORDER BY uploaded_at, id
      """, (rs, index) -> uuid(rs, "photo_uuid"), order.id().toString());
    Quote quote = jdbc.query("""
      SELECT service_type,estimated_exit,specifications,vehicle_condition,actions_performed,
        diagnosis,items,total,issued_at FROM repair_order_quotes WHERE order_id=UUID_TO_BIN(?)
      """, (rs, index) -> new Quote("CT-" + order.folio().substring(3), rs.getString("service_type"),
        instant(rs, "estimated_exit"), rs.getString("specifications"), rs.getString("vehicle_condition"),
        rs.getString("actions_performed"), rs.getString("diagnosis"), readLines(rs.getString("items")),
        rs.getBigDecimal("total"), order.responsible(), instant(rs, "issued_at")),
      order.id().toString()).stream().findFirst().orElse(null);
    return new Detail(order.id(), order.folio(), order.workshopId(), order.workshop(), order.clientId(),
      order.customer(), order.email(), order.vehicleId(), order.vin(), order.plate(), order.vehicle(),
      order.intake(), order.state(), order.revision(), order.receivedAt(), order.responsibleId(),
      order.responsible(), order.handedAt(), photos, quote);
  }

  void correct(UUID id, Intake intake) {
    jdbc.update("UPDATE repair_orders SET intake=?,mileage=?,revision=revision+1 WHERE id=UUID_TO_BIN(?)",
      intake.notes().strip(), intake.mileage(), id.toString());
  }

  void assign(UUID id, Option technician) {
    jdbc.update("""
      UPDATE repair_orders SET responsible_id=UUID_TO_BIN(?),responsible_name=?,revision=revision+1
      WHERE id=UUID_TO_BIN(?)
      """, technician.id().toString(), technician.name(), id.toString());
  }

  void handoff(UUID id, UUID actor) {
    jdbc.update("""
      UPDATE repair_orders SET state='DIAGNOSTICO',handed_at=CURRENT_TIMESTAMP(6),
        handed_by=UUID_TO_BIN(?),revision=revision+1 WHERE id=UUID_TO_BIN(?)
      """, actor.toString(), id.toString());
  }

  List<Option> technicians(UUID workshop) {
    return jdbc.query("""
      SELECT BIN_TO_UUID(u.id) AS user_uuid,u.full_name FROM users u
      JOIN user_workshops uw ON uw.user_id=u.id
      WHERE uw.workshop_id=UUID_TO_BIN(?) AND u.enabled AND EXISTS (
        SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id
        WHERE ur.user_id=u.id AND r.code IN ('MECHANIC','MECHANIC_CHIEF'))
      ORDER BY u.full_name,u.id
      """, (rs, i) -> new Option(uuid(rs, "user_uuid"), rs.getString("full_name")), workshop.toString());
  }

  void addPhoto(UUID id, UUID order, Photo photo) {
    jdbc.update("""
      INSERT INTO repair_order_photos(id,order_id,content_type,image_data)
      VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?)
      """, id.toString(), order.toString(), photo.contentType(), photo.bytes());
  }

  Optional<Photo> photo(UUID order, UUID photo) {
    return jdbc.query("""
      SELECT content_type,image_data FROM repair_order_photos
      WHERE order_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)
      """, (rs, i) -> new Photo(rs.getString(1), rs.getBytes(2)), order.toString(),
      photo.toString()).stream().findFirst();
  }

  void quote(UUID id, UUID actor, IssueQuote input, List<Line> lines, BigDecimal total) {
    jdbc.update("""
      INSERT INTO repair_order_quotes(order_id,service_type,estimated_exit,specifications,vehicle_condition,
        actions_performed,diagnosis,items,total,issued_by)
      VALUES(UUID_TO_BIN(?),?,?,?,?,?,?,?,?,UUID_TO_BIN(?))
      """, id.toString(), input.serviceType().strip(), java.sql.Timestamp.from(input.estimatedExit()),
      input.specifications().strip(), input.vehicleCondition().strip(), input.actionsPerformed().strip(),
      input.diagnosis().strip(), write(lines), total, actor.toString());
    jdbc.update("UPDATE repair_orders SET state='COTIZADA',revision=revision+1 WHERE id=UUID_TO_BIN(?)", id.toString());
  }

  String write(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("No se pudo serializar el registro de la orden", e);
    }
  }

  private List<Line> readLines(String value) {
    try {
      return json.readValue(value, new TypeReference<List<Line>>() {});
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("No se pudieron leer las partidas", e);
    }
  }

  private Detail mapDetail(ResultSet rs) throws SQLException {
    return new Detail(uuid(rs, "order_uuid"), folio(rs), uuid(rs, "workshop_uuid"),
      rs.getString("workshop_name"), uuid(rs, "client_uuid"), rs.getString("client_name"),
      rs.getString("client_email"), uuid(rs, "vehicle_uuid"), rs.getString("vin"), rs.getString("plate"),
      rs.getString("vehicle_label"), new Intake(rs.getString("intake"), rs.getObject("mileage", Long.class)),
      rs.getString("state"), rs.getLong("revision"), instant(rs, "received_at"), uuid(rs, "responsible_uuid"),
      rs.getString("responsible_name"), instant(rs, "handed_at"), List.of(), null);
  }

  private static String folio(ResultSet rs) throws SQLException {
    return "OT-" + String.format(java.util.Locale.ROOT, "%08d", rs.getLong("folio_number"));
  }

  private static UUID uuid(ResultSet rs, String column) throws SQLException {
    var value = rs.getString(column);
    return value == null ? null : UUID.fromString(value);
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    var value = rs.getTimestamp(column);
    return value == null ? null : value.toInstant();
  }

  private static String key(UUID id) { return id == null ? null : id.toString(); }
}
