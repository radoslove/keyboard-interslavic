#!/usr/bin/env python3
"""Adds the columns de nl es fr it ro to android-app/.../assets/learn_sets.tsv
(the ready word sets), from the table below. Run once per change of the table:

    python3 tools/add_west_sets.py

A column already there is rewritten from the table; other columns are untouched.
"""
import os
LANGS = ["de", "nl", "es", "fr", "it", "ro"]
T = """
greet/#|Begrüßungen|Begroetingen|Saludos|Salutations|Saluti|Saluturi
hello|hallo|hallo|hola|bonjour|ciao|salut
good_morning|guten Morgen|goedemorgen|buenos días|bonjour|buongiorno|bună dimineața
good_evening|guten Abend|goedenavond|buenas tardes|bonsoir|buonasera|bună seara
good_night|gute Nacht|goedenacht|buenas noches|bonne nuit|buonanotte|noapte bună
goodbye|auf Wiedersehen|tot ziens|adiós|au revoir|arrivederci|la revedere
please|bitte|alsjeblieft|por favor|s’il vous plaît|per favore|vă rog
thank_you|danke|dank je|gracias|merci|grazie|mulțumesc
sorry|Entschuldigung|sorry|perdón|désolé|scusa|scuze
yes|ja|ja|sí|oui|sì|da
no|nein|nee|no|non|no|nu
how_are_you|wie geht’s?|hoe gaat het?|¿cómo estás?|comment ça va ?|come stai?|ce mai faci?
num/#|Zahlen|Getallen|Números|Nombres|Numeri|Numere
one|eins|een|uno|un|uno|unu
two|zwei|twee|dos|deux|due|doi
three|drei|drie|tres|trois|tre|trei
four|vier|vier|cuatro|quatre|quattro|patru
five|fünf|vijf|cinco|cinq|cinque|cinci
six|sechs|zes|seis|six|sei|șase
seven|sieben|zeven|siete|sept|sette|șapte
eight|acht|acht|ocho|huit|otto|opt
nine|neun|negen|nueve|neuf|nove|nouă
ten|zehn|tien|diez|dix|dieci|zece
hundred|hundert|honderd|cien|cent|cento|o sută
days/#|Tage|Dagen|Días|Jours|Giorni|Zile
monday|Montag|maandag|lunes|lundi|lunedì|luni
tuesday|Dienstag|dinsdag|martes|mardi|martedì|marți
wednesday|Mittwoch|woensdag|miércoles|mercredi|mercoledì|miercuri
thursday|Donnerstag|donderdag|jueves|jeudi|giovedì|joi
friday|Freitag|vrijdag|viernes|vendredi|venerdì|vineri
saturday|Samstag|zaterdag|sábado|samedi|sabato|sâmbătă
sunday|Sonntag|zondag|domingo|dimanche|domenica|duminică
today|heute|vandaag|hoy|aujourd’hui|oggi|azi
tomorrow|morgen|morgen|mañana|demain|domani|mâine
yesterday|gestern|gisteren|ayer|hier|ieri|ieri
colors/#|Farben|Kleuren|Colores|Couleurs|Colori|Culori
red|rot|rood|rojo|rouge|rosso|roșu
blue|blau|blauw|azul|bleu|blu|albastru
green|grün|groen|verde|vert|verde|verde
yellow|gelb|geel|amarillo|jaune|giallo|galben
white|weiß|wit|blanco|blanc|bianco|alb
black|schwarz|zwart|negro|noir|nero|negru
grey|grau|grijs|gris|gris|grigio|gri
brown|braun|bruin|marrón|marron|marrone|maro
pink|rosa|roze|rosa|rose|rosa|roz
purple|lila|paars|morado|violet|viola|violet
family/#|Familie|Familie|Familia|Famille|Famiglia|Familie
mother|Mutter|moeder|madre|mère|madre|mamă
father|Vater|vader|padre|père|padre|tată
brother|Bruder|broer|hermano|frère|fratello|frate
sister|Schwester|zus|hermana|sœur|sorella|soră
son|Sohn|zoon|hijo|fils|figlio|fiu
daughter|Tochter|dochter|hija|fille|figlia|fiică
grandmother|Großmutter|grootmoeder|abuela|grand-mère|nonna|bunică
grandfather|Großvater|grootvader|abuelo|grand-père|nonno|bunic
husband|Ehemann|echtgenoot|marido|mari|marito|soț
wife|Ehefrau|echtgenote|esposa|femme|moglie|soție
child|Kind|kind|niño|enfant|bambino|copil
food/#|Essen|Eten|Comida|Nourriture|Cibo|Mâncare
bread|Brot|brood|pan|pain|pane|pâine
water|Wasser|water|agua|eau|acqua|apă
milk|Milch|melk|leche|lait|latte|lapte
meat|Fleisch|vlees|carne|viande|carne|carne
fish|Fisch|vis|pescado|poisson|pesce|pește
cheese|Käse|kaas|queso|fromage|formaggio|brânză
apple|Apfel|appel|manzana|pomme|mela|măr
egg|Ei|ei|huevo|œuf|uovo|ou
coffee|Kaffee|koffie|café|café|caffè|cafea
tea|Tee|thee|té|thé|tè|ceai
soup|Suppe|soep|sopa|soupe|zuppa|supă
salt|Salz|zout|sal|sel|sale|sare
home/#|Zuhause|Huis|Casa|Maison|Casa|Casă
house|Haus|huis|casa|maison|casa|casă
room|Zimmer|kamer|habitación|pièce|stanza|cameră
door|Tür|deur|puerta|porte|porta|ușă
window|Fenster|raam|ventana|fenêtre|finestra|fereastră
table|Tisch|tafel|mesa|table|tavolo|masă
chair|Stuhl|stoel|silla|chaise|sedia|scaun
bed|Bett|bed|cama|lit|letto|pat
kitchen|Küche|keuken|cocina|cuisine|cucina|bucătărie
key|Schlüssel|sleutel|llave|clé|chiave|cheie
bathroom|Badezimmer|badkamer|baño|salle de bains|bagno|baie
time/#|Zeit|Tijd|Tiempo|Temps|Tempo|Timp
day|Tag|dag|día|jour|giorno|zi
night|Nacht|nacht|noche|nuit|notte|noapte
week|Woche|week|semana|semaine|settimana|săptămână
month|Monat|maand|mes|mois|mese|lună
year|Jahr|jaar|año|année|anno|an
hour|Stunde|uur|hora|heure|ora|oră
minute|Minute|minuut|minuto|minute|minuto|minut
morning|Morgen|ochtend|mañana|matin|mattina|dimineață
evening|Abend|avond|tarde|soir|sera|seară
now|jetzt|nu|ahora|maintenant|adesso|acum
"""
tab = {}
for line in T.strip().split("\n"):
    f = line.split("|"); assert len(f) == 7, line
    tab[f[0]] = f[1:]
p = os.path.join(os.path.dirname(__file__), "..", "android-app", "app", "src", "main", "assets", "learn_sets.tsv")
lines = open(p, encoding="utf-8").read().split("\n")
head = lines[0].split("\t")
for l in LANGS:
    if l not in head: head.append(l)
out = ["\t".join(head)]; used = set()
for line in lines[1:]:
    if not line.strip(): out.append(line); continue
    f = line.split("\t"); f += [""] * (len(head) - len(f))
    key = f[0] + "/#" if f[1] == "#" else f[1]
    assert key in tab, key
    used.add(key)
    for l, v in zip(LANGS, tab[key]): f[head.index(l)] = v
    out.append("\t".join(f))
assert used == set(tab), set(tab) - used
open(p, "w", encoding="utf-8").write("\n".join(out))
print(len(used), "rows")
