# Plan — moteur natif de Banshee

## Principe

- Le jeu livré est un moteur Java natif : objets typés, aucune émulation (ni processeur, ni mémoire, ni chipset).
- La référence exécutable est l'ancien portage, une traduction du programme d'origine, gardé **hors du dépôt** (dossier
  de travail, jamais versionné ni livré). Les fiches de comportement sont aussi hors du dépôt (`../audit`).
- Le moteur est écrit d'après ces fiches, puis comparé à la référence : mêmes entrées, même graine, état du monde
  comparé à chaque pas de jeu, image comparée au pixel.
- Les bugs d'origine sont gardés par défaut ; une correction est un écart listé, derrière `originalBugs`.
- Toute l'arithmétique du processeur d'origine qui change les trajectoires (débordements, mots signés, divisions)
  est regroupée dans une seule classe, `fr.eloane.banshee.engine.Fixed`.

## Outils de comparaison (phase 0)

- [x] Référence sans affichage, déterministe (hors de ce dépôt) : démo ou partie avec un script
      d'entrées `image p1 p2` → une ligne d'état du monde par image.
- [x] Traces de référence des démos du mode attract (4 niveaux) dans `../traces` (hors dépôt).
- [x] Traces de parties scriptées (`../traces/inputs`) : chaque niveau, 1 et 2 joueurs, entrées pseudo-aléatoires,
      option vies infinies (implémentée à l'identique des deux côtés) pour atteindre les boss ; pas d'invincibilité.
- [x] Test lockstep (`gradlew lockstep`, à part de `test`) : rejoue les traces avec le moteur natif, donne la
      première image divergente et le champ en cause. Le dépôt ne dépend que du format des traces, pas de
      la référence.
- [x] Enrichir les traces : images de référence comparées au pixel, sons demandés par image, enchaînement des
      niveaux, difficultés Facile et Difficile, abandon.

## Moteur natif, sous-système par sous-système

1. [x] Chargement d'un niveau, défilement (avant, arrière, accéléré, boucles), nombres aléatoires, démos.
2. [x] Défilement et décor (couches, brume, nuages, lumière).
3. [x] Joueurs : déplacement, looping, armes, power-ups, bouclier, vies, deux joueurs.
4. [x] Machine de scripts des ennemis et leurs routines spéciales (tourelles, boss).
5. [x] Collisions, tirs, explosions, bonus, score.
6. [x] Rendu : objets, sprites matériels des boss, priorités, effets de palette, HUD.
7. [x] Bruitages (priorités des voies, périodes) ; `speaker.step()` après chaque pas.
8. [x] Démos du mode attract, fin de niveau, page de mission, game over, enchaînement des niveaux.

Chaque étape : un commit, test lockstep vert sur les traces concernées. État : les 4 démos et les parties
scriptées des 5 niveaux (1 et 2 joueurs, enchaînement complet, Facile/Difficile) sont identiques à la référence :
état du monde, sons demandés et images au pixel. Reste : sprite de départ, contrôle à la souris.

## Extraction

- [x] Disquettes trouvées, reconnues et lues par amiga-port-kit (`config_adf.json`), sans téléchargement.
- [x] Remplacer le relevé des sons qui parcourt le code du jeu par une table de données (cadences des samples).
- [x] Documenter les formats dans `docs/FORMATS.md`, sans adresse.

## Fin

- [ ] Nouvel historique git sans le code dérivé de l'original ; anciennes releases retirées.
