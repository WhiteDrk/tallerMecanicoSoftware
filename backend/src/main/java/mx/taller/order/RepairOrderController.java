package mx.taller.order;

import static mx.taller.order.RepairOrderData.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/orders")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','RECEPCIONISTA','SECRETARIA','MANAGER','MECHANIC','MECHANIC_CHIEF')")
public class RepairOrderController {
  private final RepairOrderFacade facade;

  public RepairOrderController(RepairOrderFacade facade) { this.facade = facade; }

  @GetMapping("/workshops")
  public List<Option> workshops(Authentication auth) { return facade.available(auth.getName()); }

  @GetMapping("/{workshopId}/vehicles")
  public VehicleOption vehicle(@PathVariable UUID workshopId, @RequestParam @Size(max = 5) String criterion,
      @RequestParam @NotBlank @Size(max = 64) String value, Authentication auth) {
    return facade.lookup(workshopId, criterion, value, auth.getName());
  }

  @GetMapping("/{workshopId}/technicians")
  public List<Option> technicians(@PathVariable UUID workshopId, Authentication auth) {
    return facade.technicians(workshopId, auth.getName());
  }

  @GetMapping("/{workshopId}")
  public Page list(@PathVariable UUID workshopId, @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
      Authentication auth) {
    return facade.list(workshopId, page, auth.getName());
  }

  @GetMapping("/{workshopId}/{id}")
  public Detail detail(@PathVariable UUID workshopId, @PathVariable UUID id, Authentication auth) {
    return facade.detail(workshopId, id, auth.getName());
  }

  @PostMapping("/{workshopId}")
  @PreAuthorize("hasAnyRole('ADMINISTRADOR','RECEPCIONISTA','SECRETARIA')")
  @ResponseStatus(HttpStatus.CREATED)
  public Detail open(@PathVariable UUID workshopId, @Valid @RequestBody Open input,
      Authentication auth, HttpServletRequest http) {
    return facade.open(workshopId, input, auth.getName(), http.getRemoteAddr());
  }

  @PutMapping("/{workshopId}/{id}/intake")
  @PreAuthorize("hasAnyRole('ADMINISTRADOR','RECEPCIONISTA','SECRETARIA')")
  public Detail correct(@PathVariable UUID workshopId, @PathVariable UUID id, @Valid @RequestBody Correction input,
      Authentication auth, HttpServletRequest http) {
    return facade.correct(workshopId, id, input, auth.getName(), http.getRemoteAddr());
  }

  @PutMapping("/{workshopId}/{id}/responsible")
  @PreAuthorize("hasAnyRole('ADMINISTRADOR','MANAGER')")
  public Detail assign(@PathVariable UUID workshopId, @PathVariable UUID id, @Valid @RequestBody Assignment input,
      Authentication auth, HttpServletRequest http) {
    return facade.assign(workshopId, id, input, auth.getName(), http.getRemoteAddr());
  }

  @PostMapping("/{workshopId}/{id}/handoff")
  @PreAuthorize("hasAnyRole('ADMINISTRADOR','MANAGER')")
  public Detail handoff(@PathVariable UUID workshopId, @PathVariable UUID id, @Valid @RequestBody Handoff input,
      Authentication auth, HttpServletRequest http) {
    return facade.handoff(workshopId, id, input, auth.getName(), http.getRemoteAddr());
  }

  @PostMapping(value = "/{workshopId}/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasAnyRole('ADMINISTRADOR','RECEPCIONISTA')")
  public Detail upload(@PathVariable UUID workshopId, @PathVariable UUID id, @RequestPart MultipartFile photo,
      Authentication auth, HttpServletRequest http) {
    return facade.addPhoto(workshopId, id, photo, auth.getName(), http.getRemoteAddr());
  }

  @GetMapping("/{workshopId}/{id}/photos/{photoId}")
  public ResponseEntity<byte[]> photo(@PathVariable UUID workshopId, @PathVariable UUID id,
      @PathVariable UUID photoId, Authentication auth) {
    Photo photo = facade.photo(workshopId, id, photoId, auth.getName());
    return document(photo.bytes(), MediaType.parseMediaType(photo.contentType()),
      "evidencia-" + photoId + (photo.contentType().equals("image/png") ? ".png" : ".jpg"));
  }

  @PostMapping("/{workshopId}/{id}/quote")
  @PreAuthorize("hasAnyRole('MECHANIC','MECHANIC_CHIEF')")
  @ResponseStatus(HttpStatus.CREATED)
  public Detail quote(@PathVariable UUID workshopId, @PathVariable UUID id, @Valid @RequestBody IssueQuote input,
      Authentication auth, HttpServletRequest http) {
    return facade.issueQuote(workshopId, id, input, auth.getName(), http.getRemoteAddr());
  }

  @GetMapping("/{workshopId}/{id}/receipt.pdf")
  public ResponseEntity<byte[]> receipt(@PathVariable UUID workshopId, @PathVariable UUID id, Authentication auth)
      throws IOException {
    Detail order = facade.detail(workshopId, id, auth.getName());
    return document(RepairOrderPdf.render(order, false), MediaType.APPLICATION_PDF, order.folio() + "-ingreso.pdf");
  }

  @GetMapping("/{workshopId}/{id}/quote.pdf")
  public ResponseEntity<byte[]> quotation(@PathVariable UUID workshopId, @PathVariable UUID id, Authentication auth)
      throws IOException {
    Detail order = facade.detail(workshopId, id, auth.getName());
    if (order.quote() == null) throw RepairOrderFacade.missing();
    return document(RepairOrderPdf.render(order, true), MediaType.APPLICATION_PDF, order.quote().folio() + ".pdf");
  }

  private ResponseEntity<byte[]> document(byte[] bytes, MediaType mime, String name) {
    return ResponseEntity.ok().contentType(mime).cacheControl(CacheControl.noStore())
      .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
      .header("X-Content-Type-Options", "nosniff").body(bytes);
  }
}
