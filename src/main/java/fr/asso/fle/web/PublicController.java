package fr.asso.fle.web;

import fr.asso.fle.model.Groupe;
import fr.asso.fle.model.Seance;
import fr.asso.fle.model.StatutSeance;
import fr.asso.fle.model.UniteLocale;
import fr.asso.fle.repository.UniteLocaleRepository;
import fr.asso.fle.service.AdministrationService;
import fr.asso.fle.service.SeanceService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pages publiques, sans compte : accueil et planning de chaque unité pour les apprenants. */
@Controller
public class PublicController {

    /** Nombre de semaines de planning affichées aux apprenants. */
    private static final int SEMAINES_AFFICHEES = 5;

    private final UniteLocaleRepository uniteRepository;
    private final AdministrationService administrationService;
    private final SeanceService seanceService;
    private final DonneesStructurees donneesStructurees;

    public PublicController(UniteLocaleRepository uniteRepository,
                            AdministrationService administrationService,
                            SeanceService seanceService,
                            DonneesStructurees donneesStructurees) {
        this.uniteRepository = uniteRepository;
        this.administrationService = administrationService;
        this.seanceService = seanceService;
        this.donneesStructurees = donneesStructurees;
    }

    @GetMapping("/")
    public String accueil(Model model) {
        model.addAttribute("unites", administrationService.unitesActives());
        model.addAttribute("donneesStructurees", donneesStructurees.accueil(
                ServletUriComponentsBuilder.fromCurrentContextPath().toUriString()));
        return "index";
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/plan-du-site")
    public String planDuSite(Model model) {
        model.addAttribute("unites", administrationService.unitesActives());
        return "plan";
    }

    @GetMapping("/confidentialite")
    public String confidentialite() {
        return "confidentialite";
    }

    /** Moteurs de recherche : pages publiques seulement, jamais les espaces bénévoles. */
    @GetMapping(value = "/robots.txt", produces = "text/plain;charset=UTF-8")
    @org.springframework.web.bind.annotation.ResponseBody
    public String robots() {
        String site = ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        return "User-agent: *\n"
                + "Allow: /\n"
                + "Disallow: /admin\nDisallow: /responsable\nDisallow: /saisie\nDisallow: /login\n"
                + "Disallow: /push\nDisallow: /actuator\nDisallow: /*/calendrier.ics\n"
                + "Sitemap: " + site + "/sitemap.xml\n";
    }

    /** Plan du site pour les moteurs de recherche : accueil, pages des villes, pages d'information. */
    @GetMapping(value = "/sitemap.xml", produces = "application/xml;charset=UTF-8")
    @org.springframework.web.bind.annotation.ResponseBody
    public String sitemap() {
        String site = ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        java.util.List<String> chemins = new java.util.ArrayList<>(List.of("/", "/plan-du-site", "/confidentialite"));
        administrationService.unitesActives().forEach(u -> chemins.add("/u/" + u.getSlug()));
        for (String c : chemins) {
            x.append("  <url><loc>").append(site).append(c).append("</loc></url>\n");
        }
        return x.append("</urlset>\n").toString();
    }

    @GetMapping("/u/{slug}")
    public String planning(@PathVariable String slug,
                           @RequestParam(required = false) Long groupe,
                              Model model,
                           RedirectAttributes ra) {
        UniteLocale unite = uniteRepository.findBySlugAndActiveTrue(slug).orElse(null);
        if (unite == null) {
            // Unité en pause : retour à l'accueil plutôt qu'une page d'erreur. Adresse inconnue : 404.
            if (!uniteRepository.existsBySlug(slug)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            ra.addFlashAttribute("info", "Cette unité n'a pas de cours en ce moment. Choisissez votre ville ci-dessous.");
            return "redirect:/";
        }

        List<Groupe> groupes = administrationService.groupes(unite);
        LocalDate aujourdHui = LocalDate.now();
        List<Seance> seances = seanceService.seancesEntre(unite, aujourdHui, aujourdHui.plusWeeks(SEMAINES_AFFICHEES))
                .stream()
                .filter(s -> groupe == null || s.getGroupe().getId().equals(groupe))
                .toList();

        // Séances regroupées par jour, dans l'ordre chronologique.
        Map<LocalDate, List<Seance>> parJour = new LinkedHashMap<>();
        for (Seance s : seances) {
            parJour.computeIfAbsent(s.getDate(), d -> new java.util.ArrayList<>()).add(s);
        }

        // Alertes : séances annulées ou déplacées à venir → affichées en toast et en bandeau.
        List<Seance> alertes = seances.stream()
                .filter(s -> s.getStatut() != StatutSeance.PREVUE)
                .toList();

        model.addAttribute("unite", unite);
        model.addAttribute("groupes", groupes);
        model.addAttribute("groupeChoisi", groupe);
        model.addAttribute("parJour", parJour);
        model.addAttribute("alertes", alertes);
        model.addAttribute("aujourdHui", aujourdHui);
        model.addAttribute("recemment", LocalDateTime.now().minusDays(7));

        // Abonnement au calendrier (.ics) : agenda du téléphone, Google Agenda, téléchargement
        String ics = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/u/{slug}/calendrier.ics")
                .queryParamIfPresent("groupe", java.util.Optional.ofNullable(groupe))
                .buildAndExpand(unite.getSlug()).toUriString();
        String webcal = ics.replaceFirst("^https?://", "webcal://");
        model.addAttribute("titrePartage", "Cours de français à " + unite.getNom());
        model.addAttribute("descriptionPage", "Cours de français gratuits à " + unite.getNom()
                + " : les prochaines dates, les annulations et les reports. Sans inscription.");
        model.addAttribute("lienIcs", ics);
        model.addAttribute("manifestUrl", "/u/" + unite.getSlug() + "/manifest.json");
        model.addAttribute("lienWebcal", webcal);
        model.addAttribute("donneesStructurees", donneesStructurees.unite(
                ServletUriComponentsBuilder.fromCurrentContextPath().toUriString(), unite));
        model.addAttribute("lienGoogle", "https://calendar.google.com/calendar/render?cid="
                + java.net.URLEncoder.encode(webcal, java.nio.charset.StandardCharsets.UTF_8));
        return "public/unite";
    }
}
