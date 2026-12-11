#!/usr/bin/env python3
"""Adds the columns de nl es fr it ro (da sv 261211) to android-app/.../assets/learn_sets.tsv
(the ready word sets), from the table below. Run once per change of the table:

    python3 tools/add_west_sets.py

A column already there is rewritten from the table; other columns are untouched.
"""
import os
LANGS = ["de", "nl", "es", "fr", "it", "ro", "da", "sv"]
T = """
greet/#|Begrüßungen|Begroetingen|Saludos|Salutations|Saluti|Saluturi|Hilsner|Hälsningar
hello|hallo|hallo|hola|bonjour|ciao|salut|hej|hej
good_morning|guten Morgen|goedemorgen|buenos días|bonjour|buongiorno|bună dimineața|godmorgen|god morgon
good_evening|guten Abend|goedenavond|buenas tardes|bonsoir|buonasera|bună seara|godaften|god kväll
good_night|gute Nacht|goedenacht|buenas noches|bonne nuit|buonanotte|noapte bună|godnat|god natt
goodbye|auf Wiedersehen|tot ziens|adiós|au revoir|arrivederci|la revedere|farvel|hej då
please|bitte|alsjeblieft|por favor|s’il vous plaît|per favore|vă rog|vær så venlig|snälla
thank_you|danke|dank je|gracias|merci|grazie|mulțumesc|tak|tack
sorry|Entschuldigung|sorry|perdón|désolé|scusa|scuze|undskyld|förlåt
yes|ja|ja|sí|oui|sì|da|ja|ja
no|nein|nee|no|non|no|nu|nej|nej
how_are_you|wie geht’s?|hoe gaat het?|¿cómo estás?|comment ça va ?|come stai?|ce mai faci?|hvordan har du det?|hur mår du?
num/#|Zahlen|Getallen|Números|Nombres|Numeri|Numere|Tal|Tal
one|eins|een|uno|un|uno|unu|en|ett
two|zwei|twee|dos|deux|due|doi|to|två
three|drei|drie|tres|trois|tre|trei|tre|tre
four|vier|vier|cuatro|quatre|quattro|patru|fire|fyra
five|fünf|vijf|cinco|cinq|cinque|cinci|fem|fem
six|sechs|zes|seis|six|sei|șase|seks|sex
seven|sieben|zeven|siete|sept|sette|șapte|syv|sju
eight|acht|acht|ocho|huit|otto|opt|otte|åtta
nine|neun|negen|nueve|neuf|nove|nouă|ni|nio
ten|zehn|tien|diez|dix|dieci|zece|ti|tio
hundred|hundert|honderd|cien|cent|cento|o sută|hundrede|hundra
days/#|Tage|Dagen|Días|Jours|Giorni|Zile|Dage|Dagar
monday|Montag|maandag|lunes|lundi|lunedì|luni|mandag|måndag
tuesday|Dienstag|dinsdag|martes|mardi|martedì|marți|tirsdag|tisdag
wednesday|Mittwoch|woensdag|miércoles|mercredi|mercoledì|miercuri|onsdag|onsdag
thursday|Donnerstag|donderdag|jueves|jeudi|giovedì|joi|torsdag|torsdag
friday|Freitag|vrijdag|viernes|vendredi|venerdì|vineri|fredag|fredag
saturday|Samstag|zaterdag|sábado|samedi|sabato|sâmbătă|lørdag|lördag
sunday|Sonntag|zondag|domingo|dimanche|domenica|duminică|søndag|söndag
today|heute|vandaag|hoy|aujourd’hui|oggi|azi|i dag|i dag
tomorrow|morgen|morgen|mañana|demain|domani|mâine|i morgen|i morgon
yesterday|gestern|gisteren|ayer|hier|ieri|ieri|i går|i går
colors/#|Farben|Kleuren|Colores|Couleurs|Colori|Culori|Farver|Färger
red|rot|rood|rojo|rouge|rosso|roșu|rød|röd
blue|blau|blauw|azul|bleu|blu|albastru|blå|blå
green|grün|groen|verde|vert|verde|verde|grøn|grön
yellow|gelb|geel|amarillo|jaune|giallo|galben|gul|gul
white|weiß|wit|blanco|blanc|bianco|alb|hvid|vit
black|schwarz|zwart|negro|noir|nero|negru|sort|svart
grey|grau|grijs|gris|gris|grigio|gri|grå|grå
brown|braun|bruin|marrón|marron|marrone|maro|brun|brun
pink|rosa|roze|rosa|rose|rosa|roz|lyserød|rosa
purple|lila|paars|morado|violet|viola|violet|lilla|lila
family/#|Familie|Familie|Familia|Famille|Famiglia|Familie|Familie|Familj
mother|Mutter|moeder|madre|mère|madre|mamă|mor|mor
father|Vater|vader|padre|père|padre|tată|far|far
brother|Bruder|broer|hermano|frère|fratello|frate|bror|bror
sister|Schwester|zus|hermana|sœur|sorella|soră|søster|syster
son|Sohn|zoon|hijo|fils|figlio|fiu|søn|son
daughter|Tochter|dochter|hija|fille|figlia|fiică|datter|dotter
grandmother|Großmutter|grootmoeder|abuela|grand-mère|nonna|bunică|bedstemor|mormor
grandfather|Großvater|grootvader|abuelo|grand-père|nonno|bunic|bedstefar|morfar
husband|Ehemann|echtgenoot|marido|mari|marito|soț|mand|man
wife|Ehefrau|echtgenote|esposa|femme|moglie|soție|kone|fru
child|Kind|kind|niño|enfant|bambino|copil|barn|barn
food/#|Essen|Eten|Comida|Nourriture|Cibo|Mâncare|Mad|Mat
bread|Brot|brood|pan|pain|pane|pâine|brød|bröd
water|Wasser|water|agua|eau|acqua|apă|vand|vatten
milk|Milch|melk|leche|lait|latte|lapte|mælk|mjölk
meat|Fleisch|vlees|carne|viande|carne|carne|kød|kött
fish|Fisch|vis|pescado|poisson|pesce|pește|fisk|fisk
cheese|Käse|kaas|queso|fromage|formaggio|brânză|ost|ost
apple|Apfel|appel|manzana|pomme|mela|măr|æble|äpple
egg|Ei|ei|huevo|œuf|uovo|ou|æg|ägg
coffee|Kaffee|koffie|café|café|caffè|cafea|kaffe|kaffe
tea|Tee|thee|té|thé|tè|ceai|te|te
soup|Suppe|soep|sopa|soupe|zuppa|supă|suppe|soppa
salt|Salz|zout|sal|sel|sale|sare|salt|salt
home/#|Zuhause|Huis|Casa|Maison|Casa|Casă|Hjem|Hem
house|Haus|huis|casa|maison|casa|casă|hus|hus
room|Zimmer|kamer|habitación|pièce|stanza|cameră|værelse|rum
door|Tür|deur|puerta|porte|porta|ușă|dør|dörr
window|Fenster|raam|ventana|fenêtre|finestra|fereastră|vindue|fönster
table|Tisch|tafel|mesa|table|tavolo|masă|bord|bord
chair|Stuhl|stoel|silla|chaise|sedia|scaun|stol|stol
bed|Bett|bed|cama|lit|letto|pat|seng|säng
kitchen|Küche|keuken|cocina|cuisine|cucina|bucătărie|køkken|kök
key|Schlüssel|sleutel|llave|clé|chiave|cheie|nøgle|nyckel
bathroom|Badezimmer|badkamer|baño|salle de bains|bagno|baie|badeværelse|badrum
time/#|Zeit|Tijd|Tiempo|Temps|Tempo|Timp|Tid|Tid
day|Tag|dag|día|jour|giorno|zi|dag|dag
night|Nacht|nacht|noche|nuit|notte|noapte|nat|natt
week|Woche|week|semana|semaine|settimana|săptămână|uge|vecka
month|Monat|maand|mes|mois|mese|lună|måned|månad
year|Jahr|jaar|año|année|anno|an|år|år
hour|Stunde|uur|hora|heure|ora|oră|time|timme
minute|Minute|minuut|minuto|minute|minuto|minut|minut|minut
morning|Morgen|ochtend|mañana|matin|mattina|dimineață|morgen|morgon
evening|Abend|avond|tarde|soir|sera|seară|aften|kväll
now|jetzt|nu|ahora|maintenant|adesso|acum|nu|nu
"""
tab = {}
for line in T.strip().split("\n"):
    f = line.split("|"); assert len(f) == 9, line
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
open(p, "w", encoding="utf-8", newline="\n").write("\n".join(out))
print(len(used), "rows")
