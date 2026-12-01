package mx.taller.order;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@EnabledIfEnvironmentVariable(named = "QA_ORDERS_URL", matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/taller_orders_qa(?:\\?.*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
  "spring.datasource.url=${QA_ORDERS_URL}", "spring.datasource.username=${QA_ORDERS_USER}",
  "spring.datasource.password=${QA_ORDERS_PASSWORD}",
  "app.jwt.secret=cWEtb25seS1zeW50aGV0aWMta2V5LWZvci1sb2NhbC12ZWhpY2xlLWludGVncmF0aW9uLTIwMjYtbm90LWZvci1wcm9kdWN0aW9u"
})
@AutoConfigureMockMvc
class RepairOrderMySqlTest {
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;

  @Test
  void receivesHandsOffAndIssuesQuoteWithHistoricalVehicleData() throws Exception {
    String workshop = key(), client = key(), vehicle = key();
    String suffix = workshop.substring(0, 7).toUpperCase(java.util.Locale.ROOT);
    String oldPlate = "A" + suffix, newPlate = "B" + suffix;
    String reception = actor("RECEPCIONISTA"), secretary = actor("SECRETARIA"), manager = actor("MANAGER");
    String technician = actor("MECHANIC"), unassigned = actor("MECHANIC"), outsider = actor("RECEPCIONISTA");
    jdbc.update("""
      INSERT INTO workshops(id,name,legal_name,phone,manager_user_id,rfc,email,street,neighborhood,municipality,state,postal_code)
      VALUES(UUID_TO_BIN(?),'Taller QA','QA','5555555555',UUID_TO_BIN(?),?,'qa@example.invalid','Calle QA','Centro','Municipio','Estado','01000')
      """, workshop, manager, "QA" + suffix);
    for (String actor : List.of(reception, secretary, manager, technician, unassigned))
      jdbc.update("INSERT INTO user_workshops VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?))", actor, workshop);
    jdbc.update("""
      INSERT INTO clients(id,full_name,alternate_contact_name,birth_date,phone,phone_normalized,work_phone,email,email_normalized,
        street,neighborhood,municipality,state,postal_code,workshop_id,status_id)
      SELECT UUID_TO_BIN(?),'Elena Pérez','Contacto QA','1990-01-01',?,?,'5555555556',?,?,
        'Calle QA','Centro','Municipio','Estado','01000',UUID_TO_BIN(?),id FROM status_catalog WHERE str_valor='ACTIVO'
      """, client, "55" + suffix, "55" + suffix, client + "@example.invalid", client + "@example.invalid", workshop);
    jdbc.update("""
      INSERT INTO vehicles(id,client_id,model_id,vin,plate,plate_normalized,vehicle_year,version,serial_number,status_id)
      SELECT UUID_TO_BIN(?),UUID_TO_BIN(?),(SELECT id FROM vehicle_models WHERE name='RIO' LIMIT 1),
        ?,?,?,2024,'EX',?,id FROM status_catalog WHERE str_valor='ACTIVO'
      """, vehicle, client, "3KPF24AD3R" + suffix, oldPlate, oldPlate, "SERIE-" + suffix);
    String path = "/api/v1/orders/" + workshop;
    assertEquals(client, body(mvc.perform(get(path + "/vehicles").param("criterion", "PLATE").param("value", oldPlate.toLowerCase(java.util.Locale.ROOT))
      .with(user(secretary).roles("SECRETARIA"))).andExpect(status().isOk())).path("clientId").asText());
    Map<String, Object> intake = Map.of("notes", "Ruido al frenar", "mileage", 8500);
    mvc.perform(post(path).with(user(reception).roles("RECEPCIONISTA")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("clientId", key(), "vehicleId", vehicle, "intake", intake)))).andExpect(status().isBadRequest());
    JsonNode opened = body(mvc.perform(post(path).with(user(reception).roles("RECEPCIONISTA")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("clientId", client, "vehicleId", vehicle, "intake", intake)))).andExpect(status().isCreated()));
    String id = opened.path("id").asText();
    String order = path + "/" + id;
    assertTrue(opened.path("folio").asText().matches("OT-[0-9]{8}"));
    mvc.perform(get(order)).andExpect(status().isUnauthorized());
    mvc.perform(get(order).with(user(outsider).roles("RECEPCIONISTA"))).andExpect(status().isNotFound());
    mvc.perform(get(order).with(user(unassigned).roles("MECHANIC"))).andExpect(status().isNotFound());
    mvc.perform(get(path).with(user(reception).roles("RECEPCIONISTA"))).andExpect(status().isOk())
      .andExpect(jsonPath("$.content[0].id").value(id));
    mvc.perform(put(order + "/intake").with(user(secretary).roles("SECRETARIA")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("revision", 0, "intake", Map.of("notes", "Ruido en freno delantero", "mileage", 8500)))))
      .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
    mvc.perform(put(order + "/intake").with(user(secretary).roles("SECRETARIA")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("revision", 0, "intake", intake)))).andExpect(status().isConflict());
    var image = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(24, 24, BufferedImage.TYPE_INT_RGB), "png", image);
    var sample = new MockMultipartFile("photo", "qa.png", "image/png", image.toByteArray());
    var invalid = new MockMultipartFile("photo", "fake.png", "image/png", new byte[]{1,2,3});
    mvc.perform(multipart(order + "/photos").file(sample).with(user(secretary).roles("SECRETARIA")))
      .andExpect(status().isForbidden());
    mvc.perform(multipart(order + "/photos").file(invalid).with(user(reception).roles("RECEPCIONISTA")))
      .andExpect(status().isBadRequest());
    JsonNode photoOrder = body(mvc.perform(multipart(order + "/photos").file(sample).with(user(reception).roles("RECEPCIONISTA")))
      .andExpect(status().isOk()));
    String photo = order + "/photos/" + photoOrder.path("photos").get(0).asText();
    mvc.perform(get(photo).with(user(outsider).roles("RECEPCIONISTA"))).andExpect(status().isNotFound());
    mvc.perform(get(photo).with(user(reception).roles("RECEPCIONISTA"))).andExpect(status().isOk())
      .andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control","no-store"));
    mvc.perform(post(order + "/handoff").with(user(manager).roles("MANAGER")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("revision", 1)))).andExpect(status().isConflict());
    mvc.perform(put(order + "/responsible").with(user(manager).roles("MANAGER")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("revision", 1, "responsibleId", technician)))).andExpect(status().isOk());
    mvc.perform(post(order + "/handoff").with(user(manager).roles("MANAGER")).contentType(MediaType.APPLICATION_JSON)
      .content(write(Map.of("revision", 2)))).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("DIAGNOSTICO"));
    jdbc.update("UPDATE vehicles SET plate=?,plate_normalized=? WHERE id=UUID_TO_BIN(?)", newPlate, newPlate, vehicle);
    String quote = write(Map.of("revision", 3, "serviceType", "Frenos", "diagnosis", "Desgaste de pastillas",
      "estimatedExit", Instant.now().plus(1, ChronoUnit.DAYS), "specifications", "Pastillas delanteras",
      "vehicleCondition", "Discos sin fisuras", "actionsPerformed", "Inspección visual",
      "items", List.of(Map.of("type", "REFACCION", "description", "Juego de pastillas", "quantity", 2, "unitPrice", "120.50"),
        Map.of("type", "MANO_DE_OBRA", "description", "Instalación", "quantity", 1, "unitPrice", "333.00"))));
    mvc.perform(post(order + "/quote").with(user(unassigned).roles("MECHANIC")).contentType(MediaType.APPLICATION_JSON)
      .content(quote)).andExpect(status().isNotFound());
    mvc.perform(post(order + "/quote").with(user(technician).roles("MECHANIC")).contentType(MediaType.APPLICATION_JSON)
      .content(quote)).andExpect(status().isCreated()).andExpect(jsonPath("$.state").value("COTIZADA"))
      .andExpect(jsonPath("$.quote.total").value(574)).andExpect(jsonPath("$.plate").value(oldPlate));
    mvc.perform(post(order + "/quote").with(user(technician).roles("MECHANIC")).contentType(MediaType.APPLICATION_JSON)
      .content(quote)).andExpect(status().isConflict());
    assertPdf(order + "/receipt.pdf", reception, "Comprobante de recepción", "Ruido en freno delantero", "Elena Pérez");
    assertPdf(order + "/quote.pdf", reception, "Cotización CT-", "574.00", oldPlate, "Inspección visual", "Refacción", "Mano de obra");
    assertEquals(List.of("REPAIR_ORDER_OPENED", "REPAIR_ORDER_CORRECTED", "REPAIR_ORDER_PHOTO_ADDED",
      "REPAIR_ORDER_ASSIGNED", "REPAIR_ORDER_HANDED_TO_DIAGNOSIS", "REPAIR_QUOTE_ISSUED"),
      jdbc.queryForList("SELECT action FROM audit_events WHERE entity_id=? ORDER BY id", String.class, id));
  }

  private void assertPdf(String url, String userId, String... expected) throws Exception {
    byte[] bytes = mvc.perform(get(url).with(user(userId).roles("RECEPCIONISTA"))).andExpect(status().isOk())
      .andExpect(content().contentType("application/pdf")).andReturn().getResponse().getContentAsByteArray();
    try (var pdf = Loader.loadPDF(bytes)) {
      String text = new PDFTextStripper().getText(pdf);
      for (String phrase : expected) assertTrue(text.contains(phrase), phrase);
    }
  }

  private String actor(String role) {
    String id = key();
    jdbc.update("INSERT INTO users(id,email,full_name,password_hash,enabled) VALUES(UUID_TO_BIN(?),?,?,?,TRUE)",
      id, id + "@example.invalid", "Cuenta QA " + role, "hash-ficticio-inutilizable");
    jdbc.update("INSERT INTO user_roles SELECT UUID_TO_BIN(?),id FROM roles WHERE code=?", id, role);
    return id;
  }

  private static String key() { return UUID.randomUUID().toString(); }
  private String write(Object value) throws Exception { return json.writeValueAsString(value); }
  private JsonNode body(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
  }
}
