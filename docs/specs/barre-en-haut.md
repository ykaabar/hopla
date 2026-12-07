# Spec : « Barre en haut » et onglet Télé

Refonte de la navigation de Hopla (Android TV / Fire TV, Kotlin + Jetpack Compose). Le design actuel
plaît, mais la famille le trouve **pas assez intuitif** : trop de gestes cachés (appui long sur OK, Gauche pour
ouvrir un menu, Droite pour des actions, Gauche ×2…) et des lignes d'aide « OK : … · Gauche : … » sur chaque écran.

Maquettes validées (1280×720, couleurs et polices réelles de Hopla) :
https://claude.ai/artifact/SsFz1rDP6wb7covAbX3QJo

| Maquette | Écran |
|---|---|
| `Main` | Accueil avec la barre en haut |
| `B-Films` | Films avec la rangée de pastilles de catégories |
| `B-Categories` | Toutes les catégories |
| `B-Tele` | Onglet Télé en plein écran, bandeau ouvert |

Les tailles des maquettes sont en px pour 1280×720 : **dans l'appli, multiplier par 0,75** (une TV 1080p fait
960×540 dp, c'est la convention de `Theme.kt`). Exemple : texte 20 px sur la maquette → 15 sp.

## La règle qui guide tout

**Tout ce qu'on peut faire se voit à l'écran ; la télécommande sert à se déplacer et à valider.**
Pas d'action accessible uniquement par un appui long. Pas de menu qui apparaît sans qu'on l'ait vu.
L'appui long (`favoriteKeys` dans `Ui.kt`) peut rester comme **raccourci**, jamais comme seul chemin.

## Ce qui change, écran par écran

### 1. La barre en haut (remplace `SideMenu`)

- Nouveau composable `TopBar` (nouveau fichier `TopBar.kt`) : logo `hopla.` à gauche, une pilule d'onglets
  **Accueil · Télé · Guide · Films · Séries · Ma liste · Chercher**, à droite une icône **Réglages** (engrenage)
  et l'heure.
- Onglet courant : fond `AccentSoft`, texte `Accent`. Onglet sous la télécommande : fond `Accent`, texte `OnAccent`
  (comme `FocusRow`).
- **OK** sur un onglet change de section. Le focus sur un onglet ne change rien tout seul (pas de navigation au
  simple survol).
- **Haut** depuis la première ligne de contenu → la barre, sur l'onglet courant. **Bas** depuis la barre → le
  contenu, là où on était.
- **Retour** :
  - depuis le contenu → la barre (onglet courant) ;
  - depuis la barre, hors Accueil → Accueil ;
  - depuis la barre sur l'Accueil → le « double Retour pour quitter » existant (`MainActivity`, toast).
- **Ma liste** devient une vraie section (films, séries et chaînes favoris, en rangées), au lieu d'une rangée
  perdue dans l'accueil. Nouvelle valeur `Section.MY_LIST`.
- **Chercher** ouvre une page de recherche plein écran (on peut réutiliser `SearchResults` / `SearchScreen.kt`).
  La recherche « partout » de l'accueil passe là.
- **Réglages** (engrenage) ouvre une page simple avec de grosses lignes : *Connexion et abonnement*
  (l'écran `SetupScreen` actuel), *Catégories masquées* (`CategoriesScreen`), *Rafraîchir la playlist*,
  *Mettre à jour Hopla* (seulement si `nav.update != null`), et l'info d'abonnement (`Account.label`).
- `SideMenu.kt` est supprimé à la fin, avec `MenuFocusTest.kt` remplacé par un test de focus de la barre.
  `SortChips` (dans `SideMenu.kt`) déménage dans `Ui.kt` ou `VodHub.kt`.

### 2. Les catégories : pastilles + « Toutes »

- Sous la barre, dans **Films**, **Séries**, **Guide** et **Télé** : une rangée horizontale de pastilles
  (`LazyRow`), dans cet ordre :
  1. « À la une » (Films/Séries) ou « Mes favoris » (Télé/Guide) ;
  2. les catégories **mises en premier** (étoile jaune), clés existantes `gm:` / `gs:` dans `History` ;
     pour la Télé et le Guide, ajouter le même mécanisme (`gl:`) ;
  3. les autres catégories, dans l'ordre du fournisseur ;
  4. en dernier, une pastille « Toutes (N) » avec une icône de grille.
- Le focus qui arrive sur une pastille **change la liste affichée** après un court délai (250 ms, comme
  aujourd'hui dans `VodHub`). OK descend dans la liste.
- **« Toutes (N) »** ouvre l'écran `AllCategories` (nouveau fichier) : grille de 4 colonnes de grosses tuiles
  (nom + nombre de titres), section « En premier » en haut puis « De A à Z ». En bas, un bandeau pour la tuile
  sous la télécommande : nom, nombre, boutons **Ouvrir** et **Mettre en premier** / **Retirer du début**.
  Retour → l'écran d'avant, sur la pastille de cette catégorie si elle est dans la rangée.
- Les catégories masquées (`Parental.kt`, `Catalog.visible`) restent invisibles partout, pastilles et grille
  comprises.

### 3. L'onglet Télé (remplace l'écran « Direct »)

- `Section.LIVE` s'appelle « Télé » partout (libellé, textes).
- La chaîne joue **en plein écran** dès qu'on arrive sur l'onglet (dernière chaîne regardée, sinon la première).
- Par-dessus, un **bandeau** (voir `B-Tele`) : la barre en haut, et en bas le numéro + nom de la chaîne + programme
  en cours et suivant (EPG), la rangée de pastilles de catégories, une rangée de cartes de chaînes (numéro, nom,
  programme), la chaîne en cours en blanc avec l'anneau jaune.
- Le bandeau **s'efface après 5 s** sans touche. Bandeau caché :
  - **Haut / Bas** changent de chaîne (comportement actuel du plein écran, avec les cartes `Peek`) ;
  - **OK** ou **Gauche/Droite** font réapparaître le bandeau ;
  - **Retour** fait réapparaître le bandeau avec le focus sur la barre ; un second **Retour** → Accueil.
- Un bouton **☆ Favori** visible à côté du nom de la chaîne dans le bandeau.
- Une seule aide à l'écran, et seulement les 3 premières fois : « Haut et Bas changent de chaîne ».
- On garde ce qui existe déjà dans `LiveScreen.kt` et qui marche : anneau de chargement, `SurfaceView` en plein
  écran, chaîne précédente, touches chiffres, replay depuis le début du programme, lueur de couleur du logo.

### 4. Accueil

- Avec la barre en haut, l'accueil garde : le grand bandeau de la dernière chaîne (boutons **Regarder** et
  **☆ Favori** visibles), puis 3 ou 4 rangées maximum : **Continuer à regarder**, **Mes chaînes**,
  **Arrivés avec la dernière mise à jour**, **Ma liste**. Le reste vit dans Films et Séries.

### 5. Partout

- **Supprimer les lignes d'aide** du type « OK : … · Gauche : … · Appui long OK : … » (chercher `" : "` dans les
  chaînes, cf. `LiveScreen.kt`, `SideMenu.kt`, `CategoriesScreen.kt`, `Setup.kt`, `GuideScreen.kt`). Si une action
  a besoin d'une aide, c'est qu'il lui manque un bouton : ajouter le bouton.
- Exceptions tolérées : l'écran de saisie de connexion (« Bas : champ suivant ») et le code parental.
- **Mots de tous les jours** : « Direct » → « Télé », « Reprendre » (titre de rangée) → « Continuer à regarder »,
  « épingler » → « mettre en premier ». Le bouton « Reprendre » sur une page film reste.
- **Tailles** : rien sous 12 sp (règle déjà en place) ; titres de rangées ≥ 16 sp ; textes de cartes ≥ 13 sp.

## Hors sujet (ne pas faire ici)

Profils / « Qui regarde ? », mode simple (abandonné), clavier de recherche intégré à l'écran, version iOS,
changements du lecteur de films (`VodPlayer`), des fiches film/série (`MovieDetail`, `ShowDetail`) et de la
logique de playlist (`Playlist.kt`, `CatalogStore.kt`).

## Ordre de travail (un commit par étape, CI vert à chaque fois)

1. `TopBar` + navigation Haut/Bas/Retour sur Accueil, Films, Séries, Guide ; `SideMenu` encore présent ailleurs.
2. Pastilles de catégories + écran `AllCategories` (Films, Séries, puis Guide).
3. Onglet Télé en plein écran avec bandeau (remplace `LiveScreen` en mode liste) ; suppression de `SideMenu`.
4. Section Ma liste, page Chercher, page Réglages.
5. Nettoyage : lignes d'aide, mots, tailles ; captures d'écran à jour.

## Contraintes techniques (importantes)

- **Pas de SDK Android dans les sessions cloud** (dl.google.com est bloqué) : on ne compile pas en local, tout
  passe par le CI GitHub Actions (`.github/workflows/build.yml`, sur chaque push d'une branche autre que `main`) :
  `./gradlew testDebugUnitTest assembleDebug`.
- Lire un échec CI : `gh api repos/ykaabar/hopla/actions/runs?branch=<branche>&per_page=1`, puis
  `gh api repos/ykaabar/hopla/actions/runs/<run>/jobs`, puis `gh api repos/ykaabar/hopla/actions/jobs/<job>/logs`,
  et chercher `e: ` (erreurs Kotlin) et `FAILED`.
- **Captures d'écran** : `ScreenshotTest.kt` (Robolectric + Roborazzi, 960×540 dp) ; le CI les imprime en base64
  dans le log, lignes `SHOT <nom> <n> <morceau>`. Pour les reconstruire :
  ```python
  import re, base64, io
  from PIL import Image
  parts = {}
  for l in open("log.txt", encoding="utf-8", errors="replace"):
      m = re.search(r" SHOT (\S+) (\d+) (\S+)\s*$", l)
      if m: parts.setdefault(m[1], {})[int(m[2])] = m[3]
  for n, p in parts.items():
      Image.open(io.BytesIO(base64.b64decode("".join(p[i] for i in sorted(p))))).convert("RGB").save(f"{n}.jpg", quality=85)
  ```
  Ajouter une capture par nouvel écran (barre en haut, pastilles, Toutes les catégories, Télé avec bandeau,
  Réglages) et regarder chaque capture avant de dire qu'une étape est finie. Dans les tests, la touche Haut
  depuis le contenu doit montrer la barre avec le focus.
- **Performance Fire TV** : jusqu'à 161 000 films. Jamais de tri, `cleanTitle` ou regex sur tout le catalogue
  dans la composition : en arrière-plan (`produceState` + `Dispatchers.Default`), comme dans `VodHub`. Pas de flou
  en direct (Android 11). Une seule `PlayerView` attachée au lecteur à la fois.
- **Focus TV** : utiliser `focusSoon()` (`Ui.kt`) pour le focus initial ; garder `FocusRow` / `FocusCard` pour
  l'apparence du focus (vignette qui flotte, anneau jaune).
- **Commentaires dans le code en anglais**, textes de l'appli en français, comme le reste du projet.
- **Git** : travailler sur la branche de la session, **jamais pousser sur `main`** (le propriétaire valide et
  fusionne). Les commits doivent avoir comme auteur l'adresse noreply GitHub du propriétaire ou celle de
  l'agent, jamais une adresse Gmail (GitHub refuse le push : GH007).

## Comment on sait que c'est fini

- Depuis n'importe quel écran principal : Haut amène à la barre, Retour ramène à la barre puis à l'Accueil.
- Aucune action n'exige un appui long ; aucune ligne « OK : … · Gauche : … » ne reste (hors exceptions).
- Toutes les catégories d'un fournisseur sont accessibles en deux appuis au plus depuis Films/Séries/Télé.
- L'onglet Télé s'ouvre en plein écran ; Haut/Bas zappent ; le bandeau s'efface tout seul.
- Le CI est vert et les captures montrent chaque nouvel écran.
