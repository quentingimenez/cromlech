<div align="center">

<img src="src/main/resources/assets/cromlech/icon.png" alt="Trois pierres dressées dans un contour vert" width="128">

# Cromlech

[English](README.md) · **Français**

**Déplacez un bâtiment. Voyez-le avant. Changez d'avis.**

Entourez ce que vous avez construit, poussez-le où vous voulez, comparez avant et après, puis appliquez ou annulez.<br>
Tant que vous n'appliquez pas, vous seul le voyez. Rien à installer pour les joueurs.

![Minecraft 26.4](https://img.shields.io/badge/Minecraft-26.4-5b8731?style=flat-square)
![Fabric](https://img.shields.io/badge/loader-Fabric-c9b28a?style=flat-square)
![Côté serveur](https://img.shields.io/badge/joueurs-rien_à_installer-7a5cc4?style=flat-square)
![MIT](https://img.shields.io/badge/licence-MIT-3a8fb7?style=flat-square)

<img src="docs/images/ship_after.jpg" alt="Un navire montré loin de son quai, dans un contour vert, avec un contour rouge là où il est encore" width="100%">

</div>

**Sommaire**

- Pour les bâtisseurs
  - [Quatre étapes](#quatre-étapes)
  - [Une baguette pour tout](#une-baguette-pour-tout)
  - [Choisir exactement ce qui bouge](#choisir-exactement-ce-qui-bouge)
  - [Plus qu'un déplacement](#plus-quun-déplacement)
  - [Savoir ce qui va changer](#savoir-ce-qui-va-changer)
  - [Une maison ou tout un quartier](#une-maison-ou-tout-un-quartier)
- [Pour les administrateurs](#pour-les-administrateurs)
  - [Réglages](#réglages)
  - [Commandes](#commandes)
  - [Permissions](#permissions)
  - [Bon à savoir](#bon-à-savoir)
- [Pour les développeurs](#pour-les-développeurs)
- [Crédits et licence](#crédits-et-licence)

## Quatre étapes

<table>
<tr>
<td width="50%"><img src="docs/images/ship_selection.jpg" alt="Le navire à quai, dans un contour rouge"></td>
<td width="50%"><img src="docs/images/ship_after.jpg" alt="Le navire tourné et poussé au large, dans un contour vert"></td>
</tr>
<tr>
<td align="center"><b>1. Entourez</b><br>Cliquez sur ses coins avec la baguette.</td>
<td align="center"><b>2. Poussez</b><br>Prenez-le et tournez la molette. Vous seul le voyez là.</td>
</tr>
<tr>
<td><img src="docs/images/ship_changes.jpg" alt="Les blocs qui partent en rouge, ceux qui arrivent en vert"></td>
<td><img src="docs/images/ship_applied.jpg" alt="Le navire à sa nouvelle place, sans contour"></td>
</tr>
<tr>
<td align="center"><b>3. Comparez</b><br>Avant, après, ou chaque changement en couleur.</td>
<td align="center"><b>4. Appliquez</b><br>Maintenant tout le monde le voit. Un doute ? Annulez.</td>
</tr>
</table>

## Une baguette pour tout

`/cromlech wand` vous la donne, et elle vous rappelle tout ceci dans votre inventaire.

<img src="docs/images/fr/wand.jpg" alt="La baguette dans l'inventaire, avec ce que fait chaque clic" width="100%">

| Faites ceci | Pour |
|:--|:--|
| Clic droit sur un bloc | Ajouter un point |
| Clic gauche | Retirer le dernier point |
| Accroupi + clic droit sur un point | Le prendre, puis le poser ailleurs |
| Accroupi + clic gauche sur un bloc | Laisser ce bloc de côté, ou le reprendre |
| Échanger les mains (F) | Passer d'avant à après |
| Accroupi + échanger les mains (F) | Changer la forme : côtés droits, diagonales ou boîte |
| Clic droit dans l'air | Prendre le contour, ou le bâtiment dans la vue après : la molette le pousse là où vous regardez |

Pour regarder l'après, il faut pouvoir voler : mode créatif ou spectateur. Tout a aussi sa [commande](#commandes).

## Choisir exactement ce qui bouge

- **Une boîte ou n'importe quel contour** : deux coins font une boîte, et trois suffisent pour un bâtiment en L. Les côtés restent
  droits, le long des blocs, et chaque point précise le contour. Accroupi + F passe aussitôt aux diagonales ou à une boîte.
- **La bonne hauteur** : elle monte toute seule jusqu'à la première couche vide, ou va d'où à où vous le dites.
- **Pas l'eau, pas les arbres** : `/cromlech ignore minecraft:water` laisse un bloc en place partout, et toute une famille avec son
  tag, comme `#minecraft:leaves`.

Le navire plus haut part sans la mer et sans son quai.

## Plus qu'un déplacement

- **Copier, tourner, retourner** : `/cromlech copy`, `rotate` et `mirror`. Les copies des coffres et des cadres arrivent vides :
  rien n'existe en double.
- **Un terrain qui semble intact** : `/cromlech ground heal` comble le trou laissé par un bâtiment comme le terrain autour, et
  soutient le bâtiment là où il arrive.
- **Les machines suivent** : entonnoirs, répéteurs, pistons en pleine poussée, wagonnets et objets au sol gardent ce qu'ils
  étaient en train de faire.
- **Montrer à un ami** : `/cromlech share` laisse un autre joueur regarder votre projet, et seulement regarder.

## Savoir ce qui va changer

<img src="docs/images/fr/report.jpg" alt="La fenêtre qui compte les blocs ajoutés, retirés et remplacés" width="100%">

`/cromlech report` compte ce qui sera ajouté, retiré et remplacé avant que vous disiez oui. Il vous prévient quand quelque chose
serait perdu ou ne tiendrait plus.

`/cromlech undo` remet tout en place, même après un redémarrage, et `/cromlech history` permet de choisir un changement plus
ancien. Si quelqu'un a construit là depuis, ou a enlevé quelque chose, il vous le dit avant de continuer.

Quand un bâtiment a encore bougé depuis, annuler seulement le premier déplacement ne trouve rien à ramener. Le mod donne la
liste des changements suivants au même endroit, et les annule tous une fois que vous êtes d'accord. Les refaire marche pareil.

Rien n'existe jamais en double : un bloc ne revient que de l'endroit où il est maintenant. Un bloc miné, ou déplacé plus loin par
un autre joueur, ne revient pas, et le mod vous dit qui l'a déplacé et avec quel changement.

## Une maison ou tout un quartier

<img src="docs/images/district.jpg" alt="Un quartier fortifié copié sur la mer, à côté du vrai" width="100%">

Jusqu'à 4 096 blocs, un changement se fait d'un coup. Au-dessus, et jusqu'à un million de blocs, le serveur continue
pendant que les blocs changent petit à petit : vous suivez l'avancement, et personne ne peut toucher à l'endroit entre-temps.

---

# Pour les administrateurs

1. Mettez le jar de la [dernière version](https://github.com/quentingimenez/cromlech/releases) dans `mods/`, à côté de
   [Fabric API](https://modrinth.com/mod/fabric-api). Polymer est inclus. Avant la première version, `./gradlew build` fabrique le
   jar dans `build/libs`.
2. Démarrez le serveur. Il n'y a rien d'autre à régler.

Le mod marche aussi dans un monde solo.

### Réglages

Dans `config/cromlech.properties`, lu au démarrage du serveur.

| Réglage | Par défaut | Ce qu'il fait |
|:--|:--|:--|
| `largest_selection` | `1000000` | Blocs qu'un projet peut choisir, air compris, 2 000 000 au plus. Un million prend environ 1 Go de mémoire un instant |
| `history_changes` | `100` | Changements qu'on peut annuler, ceux de tous les joueurs ensemble |
| `history_megabytes` | `500` | Place qu'ils peuvent prendre sur le disque. Le dernier est toujours gardé |

### Commandes

Elles commencent toutes par `/cromlech`.

| Commande | Ce qu'elle fait |
|:--|:--|
| `wand` | Donne la baguette |
| `new [nom]`, `open <nom>`, `list`, `delete <nom>` | Vos projets |
| `share <joueur>`, `unshare <joueur>` | Laisse quelqu'un regarder le projet |
| `auto`, `straight`, `polygon`, `box` | Ce que dessinent les points : choisi d'après eux, côtés droits, diagonales, ou tout ce qui est entre eux |
| `point [x y z]`, `point remove [numéro]`, `point clear` | Les points sans la baguette |
| `height <bas> <haut>`, `height auto` | D'où à où |
| `ignore <bloc>`, `unignore <bloc>` | Laisse un bloc ou un tag en place |
| `move`, `copy` `<direction> [blocs]` ou `<x> <y> <z>` | Où va le bâtiment |
| `frame <direction> [blocs]` | Déplace le contour et pas le bâtiment |
| `rotate 90\|180\|270`, `mirror east_west\|north_south` | Le tourne, ou le montre dans un miroir |
| `reset` | Le remet à sa place |
| `ground heal`, `ground leave` | Répare le sol, ou le laisse tel quel |
| `before`, `after`, `changes`, `hide` | Ce que vous regardez |
| `outline before\|after on\|off\|<couleur>` | Les contours que vous voyez |
| `report`, `apply` | Compte ce qui va changer, puis le fait |
| `undo [numéro]`, `redo [numéro]`, `history` | Revient en arrière, et en avant |
| `confirm`, `cancel` | Répond à une question sans sa fenêtre |

### Permissions

| Permission | Pour | Ce qu'elle permet |
|:--|:--|:--|
| `cromlech:use` | Opérateurs de niveau 2 | Préparer des projets : le monde ne change pas |
| `cromlech:apply` | Opérateurs de niveau 2 | Les appliquer, et annuler |
| `cromlech:copy` | Opérateurs de niveau 2 | Appliquer une copie ou `ground heal`, qui créent des blocs, ou les refaire : `cromlech:apply` seul ne fait que déplacer |
| `cromlech:manage` | Opérateurs de niveau 3 | Faire tout cela avec les projets des autres |

Regarder un projet qu'on partage avec vous ne demande aucune permission.

### Bon à savoir

- Un changement est écrit sur le disque avant son premier bloc. Si le serveur plante au milieu, le changement est terminé au
  démarrage suivant.
- Un changement attend que plus personne ne soit dans les contours.
- Certains blocs sont liés à leur place et ne peuvent pas bouger. Le mod vous dit lequel, et vous pouvez le laisser de côté.
- Un animal attaché à une clôture qui bouge perd sa laisse.
- Pas encore essayé : les joueurs Bedrock avec Geyser, un disque plein, et d'autres mods qui changent le monde.

# Pour les développeurs

Java 25, Fabric avec les noms de Mojang, et [Polymer](https://github.com/Patbox/polymer).
La suite prévue et les choix déjà faits sont dans la [feuille de route](ROADMAP.md) (en anglais).

| Commande | Ce qu'elle fait |
|:--|:--|
| `./gradlew verify` | Tous les contrôles : compilation, format, tests unitaires, propriétés, tests dans un vrai serveur, failles connues, et le script qui télécharge Horizon (demande `python3`) |
| `./gradlew spotlessApply` | Met le code en forme |
| `./gradlew pitest` | Tests de mutation de la géométrie |
| `./gradlew runHorizon` | Joue avec la dernière version de [Horizon](https://github.com/horizon-rust/horizon) et prend des photos. Demande un écran |
| `./gradlew runClientGameTest` | La même chose dans le jeu de Mojang |
| `./gradlew runCrash` | Tue le serveur au milieu de ses changements, encore et encore, et vérifie que rien n'est perdu |
| `./gradlew pictures -Pdemo=<archive>` | Reprend toutes les photos de cette page et l'icône |

**Les photos** sont prises dans le jeu, dans [The Spruce City](https://www.curseforge.com/minecraft/worlds/the-spruce-city) 26.4 :
téléchargez son archive, puis donnez-la à `pictures`. Les scènes sont dans `ReadmeClientTest`. Il faut un écran ; sinon,
utilisez `xvfb-run` et les bibliothèques de `.devcontainer/Dockerfile`.

Pour publier une version, augmentez `mod_version` dans `gradle.properties`, fusionnez, puis poussez le tag `v<mod_version>` : le
jar est publié une fois que `verify` et les deux jeux passent dessus.

Les textes sont dans `src/main/resources/data/cromlech/lang` (`data`, pas `assets` : le serveur les traduit pour chaque
joueur), en anglais et en français.

# Crédits et licence

La ville des photos est [The Spruce City](https://www.curseforge.com/minecraft/worlds/the-spruce-city), de **DeathDonkey1**. Elle ne
fait pas partie de ce projet : tous ses droits lui appartiennent.

Le code est sous [licence MIT](LICENSE). Le jar contient aussi des [bibliothèques sous leurs propres licences](licenses/README.md).
