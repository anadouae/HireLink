# -*- coding: utf-8 -*-
"""
Cahier des charges HireLink — version courte 8.0, état actuel au 3 décembre 2026.

Objectif : 8 à 10 pages, uniquement ce qui est livré aujourd'hui.
Pas de section vocabulaire, pas de rôle « Accès limité », pas de diagramme.
"""
from pathlib import Path

from docx import Document
from docx.enum.table import WD_TABLE_ALIGNMENT, WD_ALIGN_VERTICAL
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_TAB_ALIGNMENT
from docx.oxml import OxmlElement, parse_xml
from docx.oxml.ns import nsdecls, qn
from docx.shared import Cm, Pt, RGBColor

OUT_DIR = Path(r"C:\Users\daurinia\Desktop\HireLink\docs\cahier-des-charges")
DOCX = OUT_DIR / "HireLink_Cahier_des_charges_v8.docx"

NAVY = RGBColor(0x1F, 0x38, 0x64)
ACCENT = RGBColor(0x2E, 0x74, 0xB5)
GREY = RGBColor(0x59, 0x59, 0x59)
WHITE = RGBColor(0xFF, 0xFF, 0xFF)
HDR_FILL = "1F3864"
ZEBRA = "F2F6FC"

USABLE_CM = 17.4


def set_run(run, *, bold=False, italic=False, size=10.5, color=None):
    run.bold = bold
    run.italic = italic
    run.font.size = Pt(size)
    run.font.name = "Calibri"
    run._element.get_or_add_rPr().rFonts.set(qn("w:eastAsia"), "Calibri")
    if color is not None:
        run.font.color.rgb = color


def shade_cell(cell, fill):
    tcPr = cell._tc.get_or_add_tcPr()
    tcPr.append(parse_xml(f'<w:shd {nsdecls("w")} w:fill="{fill}" w:val="clear"/>'))


def cell_margins(cell, top=40, bottom=40, left=80, right=80):
    tcPr = cell._tc.get_or_add_tcPr()
    mar = OxmlElement("w:tcMar")
    for tag, val in (("top", top), ("bottom", bottom), ("start", left), ("end", right)):
        node = OxmlElement(f"w:{tag}")
        node.set(qn("w:w"), str(val))
        node.set(qn("w:type"), "dxa")
        mar.append(node)
    tcPr.append(mar)


def add_field(paragraph, instr, placeholder="1"):
    run = paragraph.add_run()
    fld = OxmlElement("w:fldChar")
    fld.set(qn("w:fldCharType"), "begin")
    run._r.append(fld)
    run = paragraph.add_run()
    node = OxmlElement("w:instrText")
    node.set(qn("xml:space"), "preserve")
    node.text = instr
    run._r.append(node)
    run = paragraph.add_run()
    sep = OxmlElement("w:fldChar")
    sep.set(qn("w:fldCharType"), "separate")
    run._r.append(sep)
    r = paragraph.add_run(placeholder)
    set_run(r, size=8.5, color=GREY)
    run = paragraph.add_run()
    end = OxmlElement("w:fldChar")
    end.set(qn("w:fldCharType"), "end")
    run._r.append(end)


def h1(doc, text):
    p = doc.add_heading(text, level=1)
    for run in p.runs:
        set_run(run, bold=True, size=15, color=NAVY)
    p.paragraph_format.space_before = Pt(10)
    p.paragraph_format.space_after = Pt(4)
    p.paragraph_format.keep_with_next = True
    return p


def h2(doc, text):
    p = doc.add_heading(text, level=2)
    for run in p.runs:
        set_run(run, bold=True, size=11.5, color=ACCENT)
    p.paragraph_format.space_before = Pt(8)
    p.paragraph_format.space_after = Pt(3)
    p.paragraph_format.keep_with_next = True
    return p


def para(doc, text, *, size=10.5, bold=False, italic=False, color=None, after=4):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(0)
    p.paragraph_format.space_after = Pt(after)
    p.paragraph_format.line_spacing = 1.05
    r = p.add_run(text)
    set_run(r, bold=bold, italic=italic, size=size, color=color)
    return p


def bullets(doc, items, *, size=10, after=2):
    for item in items:
        p = doc.add_paragraph(style="List Bullet")
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.space_after = Pt(after)
        p.paragraph_format.line_spacing = 1.03
        for run in p.runs:
            run.text = ""
        r = p.add_run(item)
        set_run(r, size=size)


def table(doc, headers, rows, widths, *, size=9, header_size=9, center=None):
    center = center or []
    t = doc.add_table(rows=1 + len(rows), cols=len(headers))
    t.style = "Table Grid"
    t.alignment = WD_TABLE_ALIGNMENT.CENTER
    t.autofit = False

    layout = OxmlElement("w:tblLayout")
    layout.set(qn("w:type"), "fixed")
    t._tbl.tblPr.append(layout)

    for i, head in enumerate(headers):
        cell = t.rows[0].cells[i]
        cell.width = Cm(widths[i])
        cell.vertical_alignment = WD_ALIGN_VERTICAL.CENTER
        shade_cell(cell, HDR_FILL)
        cell_margins(cell)
        p = cell.paragraphs[0]
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.space_after = Pt(0)
        r = p.add_run(head)
        set_run(r, bold=True, size=header_size, color=WHITE)

    trPr = t.rows[0]._tr.get_or_add_trPr()
    trPr.append(OxmlElement("w:tblHeader"))
    trPr.append(OxmlElement("w:cantSplit"))

    for ri, row in enumerate(rows, start=1):
        for ci, value in enumerate(row):
            cell = t.rows[ri].cells[ci]
            cell.width = Cm(widths[ci])
            cell.vertical_alignment = WD_ALIGN_VERTICAL.CENTER
            cell_margins(cell)
            if ri % 2 == 0:
                shade_cell(cell, ZEBRA)
            p = cell.paragraphs[0]
            p.paragraph_format.space_before = Pt(0)
            p.paragraph_format.space_after = Pt(0)
            p.paragraph_format.line_spacing = 1.05
            if ci in center:
                p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            text = "" if value is None else str(value)
            bold = False
            if text.startswith("**") and text.endswith("**"):
                bold = True
                text = text[2:-2]
            r = p.add_run(text)
            set_run(r, size=size, bold=bold)
        t.rows[ri]._tr.get_or_add_trPr().append(OxmlElement("w:cantSplit"))

    doc.add_paragraph().paragraph_format.space_after = Pt(1)
    return t


def setup(doc):
    section = doc.sections[0]
    section.page_width = Cm(21)
    section.page_height = Cm(29.7)
    section.top_margin = Cm(1.7)
    section.bottom_margin = Cm(1.6)
    section.left_margin = Cm(1.8)
    section.right_margin = Cm(1.8)
    section.header_distance = Cm(0.8)
    section.footer_distance = Cm(0.8)

    normal = doc.styles["Normal"]
    normal.font.name = "Calibri"
    normal.font.size = Pt(10.5)
    normal.element.get_or_add_rPr().rFonts.set(qn("w:eastAsia"), "Calibri")
    normal.paragraph_format.space_after = Pt(4)
    normal.paragraph_format.line_spacing = 1.05

    header = section.header
    hp = header.paragraphs[0]
    hp.paragraph_format.tab_stops.add_tab_stop(Cm(USABLE_CM), WD_TAB_ALIGNMENT.RIGHT)
    hp.paragraph_format.space_after = Pt(0)
    r = hp.add_run("HireLink — Cahier des charges")
    set_run(r, size=8.5, color=GREY)
    r = hp.add_run("\tv8.0 — 3 décembre 2026")
    set_run(r, size=8.5, color=GREY)
    pPr = hp._p.get_or_add_pPr()
    borders = OxmlElement("w:pBdr")
    bottom = OxmlElement("w:bottom")
    bottom.set(qn("w:val"), "single")
    bottom.set(qn("w:sz"), "6")
    bottom.set(qn("w:space"), "4")
    bottom.set(qn("w:color"), "BFBFBF")
    borders.append(bottom)
    pPr.append(borders)

    footer = section.footer
    fp = footer.paragraphs[0]
    fp.alignment = WD_ALIGN_PARAGRAPH.CENTER
    fp.paragraph_format.space_before = Pt(2)
    r = fp.add_run("Page ")
    set_run(r, size=8.5, color=GREY)
    add_field(fp, " PAGE ")
    r = fp.add_run(" sur ")
    set_run(r, size=8.5, color=GREY)
    add_field(fp, " NUMPAGES ")


def title_block(doc):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(2)
    p.paragraph_format.space_after = Pt(0)
    r = p.add_run("HireLink")
    set_run(r, bold=True, size=30, color=NAVY)

    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(0)
    p.paragraph_format.space_after = Pt(2)
    r = p.add_run("Cahier des charges — état actuel de l'application")
    set_run(r, bold=True, size=14, color=ACCENT)

    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(8)
    r = p.add_run("Version 8.0 · 3 décembre 2026 · Projet pédagogique ENSA Tétouan")
    set_run(r, size=9, color=GREY)


def build():
    doc = Document()
    setup(doc)
    props = doc.core_properties
    props.title = "HireLink — Cahier des charges v8.0 (version courte)"
    props.subject = "État actuel de l'application HireLink au 3 décembre 2026"
    props.author = "HireLink"

    title_block(doc)

    # 1
    h1(doc, "1. Présentation")
    para(doc,
         "HireLink est une application web de recrutement (ATS) qui réunit un espace candidat, un espace "
         "recruteur/organisation, un espace expert et une administration. Chaque règle et chaque quota sont "
         "appliqués côté serveur.")
    bullets(doc, [
        "Interface HTML/CSS/JavaScript sur le port 5500 ; API Spring Boot 3.3 / Java 21 sur le port 8081 ; base MariaDB sur le port 3306.",
        "Quatre espaces : candidat, recruteur/organisation, expert, administration.",
        "Aucune fonctionnalité absente n'est simulée : les badges et scores affichés reposent sur des mesures réelles.",
        "Données personnelles traitées dans le cadre de la loi 09-08 (consentement, minimisation, export, conservation).",
    ])

    # 2
    h1(doc, "2. Acteurs et droits")
    table(doc,
          ["Acteur", "Ce qu'il fait", "Droits clés"],
          [
              ["Candidat", "Profil, CV, recherche d'offres, candidature, suivi, packs d'accompagnement.",
               "Postuler et retirer une candidature ; suivre les états et entretiens ; gérer alertes, crédits IA et formule."],
              ["Recruteur / Organisation", "Offres, pipeline, entretiens, équipe, indicateurs.",
               "Créateur : invite, change les rôles, met en pause, transfère, souscrit. Recruteur : traite les offres de son périmètre. Sièges : 1 en Gratuit, 5 en HireLink Pro."],
              ["Expert", "Dossier vérifié, packs, planning, séances, avis, gains.",
               "Choisit ses packs (3 maximum) ; tient son planning ; accepte, reporte ou clôture ; répond aux avis."],
              ["Administrateur", "Vérification, modération, formules, catalogue, facturation.",
               "Valide ou refuse les experts ; modère les offres ; gère plans, promotions et factures ; consulte les journaux."],
              ["Système", "Compatibilité, progression, alertes, rappels, audit.",
               "Rappel d'entretien 24 h avant ; alerte de délai dépassé une fois par dossier ; journal en ajout seul."],
          ],
          widths=[3.3, 6.7, 7.4])

    # 3
    h1(doc, "3. Fonctionnalités")
    para(doc, "Seules les fonctions livrées et utilisables aujourd'hui sont listées.")

    h2(doc, "3.1 Candidat")
    table(doc,
          ["Fonction", "Détail"],
          [
              ["Compte", "Inscription et connexion par code e-mail à 6 chiffres (15 min) ou mot de passe ; Google de démonstration ; CAPTCHA à l'inscription, à l'oubli et après 2 échecs ; double authentification et clés d'accès facultatives ; consentement versionné."],
              ["Profil", "Identité, coordonnées, expériences, formations, langues, compétences confirmées, métiers et lieux visés, contrats ; complétude calculée sur 100 points."],
              ["CV", "Import PDF contenant du texte ou DOCX ; images et PDF scannés refusés ; sections à confirmer avant enregistrement ; annulation d'un import récent."],
              ["Recherche", "Filtres mots-clés, ville, contrat, mode de travail, niveau ; offres externes présentées à part, sans candidature HireLink ; alertes emploi."],
              ["Compatibilité (Pro)", "Score de compatibilité, sélection « offres qui vous correspondent », alerte instantanée au-delà de 60 %."],
              ["Candidature", "Offre en lecture, CV, lettre, situation, questions de l'offre ; une seule candidature active par offre ; retrait possible."],
              ["Suivi", "Mêmes états que le recruteur ; entretien avec type, date, heure et lieu ou lien ; badge de réactivité de l'entreprise ; historique des consultations (Pro, dédoublonnage 30 min)."],
          ],
          widths=[3.6, 13.8])

    h2(doc, "3.2 Recruteur et organisation")
    table(doc,
          ["Fonction", "Détail"],
          [
              ["Offres", "Assistant de création (contrat, lieu, mode, rémunération, compétences, questions), SLA de réponse ≥ 1 jour, pipeline propre à l'offre, publication, modification, clôture, duplication, archivage ; 20 publications par mois civil en Gratuit."],
              ["Candidatures", "Inbox triée par délai restant et tuile « réponses à risque » ; étapes Reçue, Examen, Présélection, Entretien ; refus uniquement avec motif ; avancement contrôlé."],
              ["Entretiens", "Sur site ou visioconférence, un seul créneau par dossier, rappel automatique 24 h avant, alerte de délai une fois par dossier."],
              ["Équipe", "Créateur et Recruteur ; seul le Créateur invite (un Recruteur uniquement), change un rôle, met en pause ou transfère ; départements avec cadenas ; journal d'audit."],
              ["Sièges", "1 en Gratuit, 5 en HireLink Pro ; un espace déjà au-delà conserve ses membres."],
              ["Aide à la décision", "Crédits d'assistance IA selon la formule ; score de compatibilité en Pro avec filtre par défaut à 80 % ; mise en avant sponsorisée, 2 000 vues par mois."],
          ],
          widths=[3.6, 13.8])

    h2(doc, "3.3 Expert")
    table(doc,
          ["Fonction", "Détail"],
          [
              ["Inscription", "Domaines, méthodes, présentation, parcours et formations ; justificatifs obligatoires : pièce d'identité, diplôme ou certification, référence professionnelle ou portfolio."],
              ["Vérification", "Trois contrôles obligatoires (identité, qualification, expérience) et dossier complet ; refus motivé ; profil visible et réservable seulement après validation."],
              ["Packs", "Trois packs maximum, choisis par l'expert depuis son espace ; l'administration peut seulement en retirer un ; aucun prix modifiable."],
              ["Planning", "Horaires hebdomadaires, jours bloqués, créneaux ponctuels ; séance réservable au moins 12 h à l'avance et jusqu'à 120 jours ; report ou annulation avec 24 h de préavis."],
              ["Séances", "Réservation payée puis affectée à un expert vérifié, actif et habilité au pack ; visioconférence ; ordre des séances et durée du pack respectés."],
              ["Avis et gains", "Avis après la clôture, une seule fois, réponse de l'expert possible ; moyenne réelle ou mention « Nouveau » (3/5) sans avis ; 85 % expert, 15 % plateforme."],
          ],
          widths=[3.6, 13.8])

    h2(doc, "3.4 Administration et fonctions transverses")
    table(doc,
          ["Fonction", "Détail"],
          [
              ["Supervision", "Comptes, organisations, offres signalées, indicateurs de respect des délais ; modération des offres et des propositions de catalogue."],
              ["Experts", "File des dossiers, consultation des justificatifs, validation ou refus ; suivi des packs et des réservations."],
              ["Facturation", "Formules et promotions, factures, journal des e-mails transactionnels."],
              ["Notifications", "Cloche et e-mail selon configuration ; préférences ; chaque notification renvoie à l'élément concerné."],
              ["Compte", "Aide candidat et aide RH distinctes, paramètres, mode sombre, export des données personnelles, journal d'audit."],
          ],
          widths=[3.6, 13.8])

    # 4
    h1(doc, "4. Règles métier appliquées par le serveur")
    table(doc,
          ["Règle", "Contrôle"],
          [
              ["Une seule candidature active par couple candidat/offre.", "Serveur"],
              ["Pipeline : Reçue → Examen → Présélection → Entretien ; les étapes d'offre et d'embauche sont dépréciées.", "Serveur"],
              ["Refus possible uniquement avec un motif non vide.", "Serveur"],
              ["SLA de réponse ≥ 1 jour à la publication ; entretien avec type et date/heure ; un seul créneau par dossier.", "Serveur"],
              ["Avancement d'un dossier : identité, CV lu, délai et ordre des étapes vérifiés ; propriétaire, département autorisé ou admin seulement.", "Serveur"],
              ["Compatibilité calculée localement ; score retiré côté serveur en formule Gratuit.", "Serveur"],
              ["Journal d'activité en ajout seul : ni modification ni suppression.", "Base et serveur"],
              ["Expert visible et réservable uniquement après vérification (3 contrôles + dossier complet) et publication.", "Serveur"],
              ["Packs choisis par l'expert ; l'administration retire seulement ; 3 packs maximum.", "Serveur"],
              ["Séance ≥ 12 h à l'avance ; réservation ≤ 120 jours ; report ou annulation ≥ 24 h.", "Serveur"],
              ["Avis après la fin de l'accompagnement, une seule fois ; moyenne réelle ou 3/5 « Nouveau ».", "Serveur"],
              ["Répartition des packs : 85 % expert, 15 % plateforme.", "Serveur"],
              ["Aucune donnée de carte complète : numéro et cryptogramme refusés ; marque et 4 derniers chiffres seulement.", "Serveur"],
              ["Quotas vérifiés côté serveur : offres, sièges, crédits IA, vues sponsorisées.", "Serveur"],
              ["Seul le Créateur invite, change un rôle, met en pause ou transfère ; seul un Recruteur est invité.", "Serveur"],
              ["Un Recruteur rattaché à un département ne traite que les offres de ce département ; le Créateur traite tout.", "Serveur"],
              ["Historique des consultations de candidatures réservé au Pro, dédoublonné sur 30 minutes.", "Serveur"],
          ],
          widths=[14.6, 2.8], center=[1])

    # 5
    h1(doc, "5. Formules et tarifs")
    h2(doc, "5.1 Candidat")
    table(doc,
          ["Fonction", "Gratuit", "Pro — 49 MAD/mois ou 490 MAD/an"],
          [
              ["Recherche, candidatures illimitées, suivi", "Oui", "Oui"],
              ["Crédits d'assistance IA", "5 / 30 jours", "500 / mois"],
              ["Score de compatibilité et offres correspondantes", "Non", "Oui"],
              ["Alerte instantanée (offre ≥ 60 %)", "Non", "Oui"],
              ["Badge Pro sur les candidatures (visuel)", "Non", "Oui"],
              ["Consultations de candidatures", "Non", "Oui (30 min)"],
              ["Qui a vu mes candidatures (dédoublonnage 30 min)", "Non", "Oui"],
          ],
          widths=[7.6, 4.2, 5.6])

    h2(doc, "5.2 Entreprise")
    table(doc,
          ["Fonction", "Gratuit", "HireLink Pro — 299 MAD/mois ou 2 990 MAD/an"],
          [
              ["Offres publiées", "20 / mois civil", "Illimitées (garde-fou : 500 actives)"],
              ["Candidatures, vues, nombre de candidats, logo", "Oui", "Oui"],
              ["Entretiens", "Oui", "Oui"],
              ["Score de compatibilité", "Non", "Oui, filtre par défaut 80 %"],
              ["Vues sponsorisées", "Non", "2 000 / mois"],
              ["Crédits d'assistance IA", "5 / mois", "5 / semaine + 400 / mois"],
              ["Sièges", "1", "5"],
          ],
          widths=[6.6, 4.4, 6.4])

    h2(doc, "5.3 Packs d'accompagnement")
    table(doc,
          ["Pack", "Prix", "Séances", "Fenêtre", "Offres ciblées"],
          [
              ["CV ciblé pour chaque offre", "299 MAD", "3 × 45 min", "2 semaines", "1"],
              ["Réussir ses entretiens", "249 MAD", "3 × 60 min", "3 semaines", "1"],
              ["Accompagnement complet", "549 MAD", "5 séances (45, 45, 60, 60, 90 min)", "4 semaines", "3, contact direct 48 h ouvrées"],
          ],
          widths=[4.8, 2.4, 4.8, 2.6, 2.8], center=[1, 3])

    # 6
    h1(doc, "6. Données et architecture")
    para(doc,
         "Les données sont créées et maintenues par des migrations versionnées (V001 à V043). En exploitation, "
         "l'application démarre en validation de schéma : une divergence entre le code et la base empêche le démarrage.")
    table(doc,
          ["Domaine", "Tables principales"],
          [
              ["Comptes et sécurité", "users, user_sessions, legal_acceptances, webauthn_credentials, email_otps"],
              ["Profil candidat", "candidate_cvs, profile_versions, user_avatars, job_alert_subscriptions"],
              ["Organisations", "organizations, memberships, organization_invitations, organization_departments, organization_events, organization_notes"],
              ["Offres et candidatures", "job_offers, offer_pipeline_stages, offer_application_questions, applications, application_status_history, application_views"],
              ["Experts et packs", "trainers, trainer_packs, prep_packs, expert_proofs, expert_applications, expert_weekly_hours, expert_blocked_days, expert_slots, expert_ratings"],
              ["Accompagnement", "prep_reservations, prep_availabilities, prep_target_offers, prep_earnings"],
              ["Facturation", "commercial_plans, billing_invoices, payment_transactions, billing_promotions"],
              ["Notifications et audit", "notifications, sent_emails, audit_logs, support_requests, ai_usage_logs"],
          ],
          widths=[4.4, 13.0])
    bullets(doc, [
        "Sécurité : BCrypt, sessions expirables, limitation de débit, CAPTCHA, téléversements limités, rendu échappé, contrôle d'accès par ressource, journal d'audit.",
        "Stockage local des fichiers ; SMTP et fournisseur d'IA optionnels ; en leur absence, e-mails journalisés et assistance en repli local.",
        "Sauvegardes avant toute migration sensible ; scripts de lancement local et jeu de données de démonstration.",
    ])

    # 7
    h1(doc, "7. Limites assumées")
    table(doc,
          ["Sujet", "État réel"],
          [
              ["Paiement", "Simulé de bout en bout : facture et reçu générés, aucun débit réel, aucune donnée de carte complète."],
              ["E-mails", "SMTP optionnel ; sans configuration, les messages sont journalisés et consultables dans l'application."],
              ["Assistance IA", "Fournisseur externe optionnel, repli local explicite."],
              ["CV", "PDF texte et DOCX uniquement ; pas de reconnaissance optique des images."],
              ["Messagerie expert", "Non proposée ; les demandes passent par le support."],
              ["Pipeline", "S'arrête à l'entretien ; les étapes d'offre et d'embauche sont dépréciées."],
              ["Non implémenté", "Parrainage, checklist d'onboarding d'organisation, enquête de satisfaction 360, application mobile native."],
              ["Devise et interface", "Dirham marocain uniquement ; interface web responsive en français."],
          ],
          widths=[3.8, 13.6])

    # 8
    h1(doc, "8. Recette")
    para(doc, "Campagne exécutée le 3 décembre 2026 sur un schéma temporaire isolé, sans SMTP, sans clé IA et sans accès à la base de démonstration.")
    table(doc,
          ["Tests exécutés", "Échecs", "Erreurs", "Ignorés", "Durée"],
          [["**434**", "**0**", "**0**", "1 (import ATS optionnel)", "8 min 51 s"]],
          widths=[3.6, 3.0, 3.0, 4.6, 3.2], center=[0, 1, 2, 3, 4])
    bullets(doc, [
        "Vérifié en service : API disponible, base de démonstration intacte, expert validé avec trois justificatifs, réservations payées planifiées, aucun avis avant la fin d'un accompagnement.",
        "Chaque affirmation du document relève d'un test exécuté, d'une vérification en service ou d'une vérification par lecture du code ; aucun scénario non exécuté n'est présenté comme validé.",
    ])

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    doc.save(str(DOCX))
    print(f"DOCX écrit : {DOCX}")


if __name__ == "__main__":
    build()
