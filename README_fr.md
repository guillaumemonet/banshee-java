# Banshee, en Java

*[English version](README.md)*

Le jeu Amiga **Banshee** (Core Design, 1994, AGA) en Java, pour **PC et Android**, lancé **à partir des disquettes du
jeu d'origine**. Le dépôt ne contient aucune donnée du jeu. C'est un portage de fan non officiel et à but non lucratif.

Le moteur est en Java natif, sans émulation. Il a été réécrit d'après le comportement du programme d'origine et comparé
pas à pas avec une référence (voir [Fidélité](#fidélité)). On peut jouer de l'introduction à la fin, à un ou deux
joueurs, avec les musiques et les bruitages ; il reste de petits écarts avec l'original. L'image est affichée par la
fenêtre d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit) (LWJGL), qui lit aussi le clavier, les
manettes et le pad tactile.

## Captures d'écran

| | | |
|:---:|:---:|:---:|
| ![Menu](screenshots/01_title_menu.png) | ![Introduction](screenshots/02_intro.png) | ![Options](screenshots/08_options.png) |
| Menu principal | Introduction | Options du jeu |
| ![Niveau 1](screenshots/03_level1_powerups.png) | ![Brume du niveau 1](screenshots/04_level1_haze.png) | ![Boss du niveau 2](screenshots/05_level2_boss.png) |
| Niveau 1 | Brume du niveau 1 | Boss du niveau 2 |
| ![Niveau 3](screenshots/06_level3.png) | ![Boss final](screenshots/07_final_boss.png) | ![Fin](screenshots/09_ending.png) |
| Niveau 3 | Boss final | Fin du jeu |

Sur Android, avec le pad tactile :

![Niveau 1 sur Android](screenshots/10_android.png)

*Ces images sont tirées de ce portage en fonctionnement. Le nom, le titre, les graphismes et tous les éléments
d'origine de Banshee restent la propriété de leurs auteurs et ayants droit respectifs.*

## Jouer

Téléchargez la dernière version depuis la page [Releases](../../releases/latest) :

- **PC (Windows)** : `Banshee-<version>-windows.zip`, à décompresser, puis lancer **`Banshee\Banshee.exe`**. Java est
  inclus, rien à installer.
- **Android** (14 ou plus récent) : `Banshee-<version>-android.apk`, à ouvrir sur le téléphone en autorisant
  l'installation depuis cette source.

## Les données du jeu

Le portage a besoin des quatre disquettes de la **version d'origine** du jeu, que vous devez posséder, sous forme
d'images **IPF** des disquettes d'origine non modifiées (le format de préservation de la Software Preservation
Society). Elles sont identifiées par leur numéro officiel au catalogue SPS :

| Disquette | Numéro SPS | Fichier IPF | Édition |
|---|---|---|---|
| Disquette 1 (volume `bans1`, le programme) | SPS 0633 | `Banshee_Disk1.ipf` | 1994, Core Design, AGA |
| Disquette 2 (volume `bans2`) | SPS 0633 | `Banshee_Disk2.ipf` | 1994, Core Design, AGA |
| Disquette 3 (volume `bans3`) | SPS 0633 | `Banshee_Disk3.ipf` | 1994, Core Design, AGA |
| Disquette 4 (volume `bans4`) | SPS 0633 | `Banshee_Disk4.ipf` | 1994, Core Design, AGA |

Les images peuvent être fournies seules ou dans un `.zip` : les disquettes sont reconnues aux numéros SPS de version et
de disquette inscrits dans le fichier (voir `config_adf.json`), quel que soit leur nom. Les autres copies (`.adf`,
versions modifiées ou crackées) ne sont pas acceptées.

Le logo d'Eloane Studio s'affiche à chaque démarrage ; au premier lancement, le programme cherche les disquettes
pendant ce temps. S'il en manque, le programme propose de
les **importer** depuis l'ordinateur ou le téléphone (**Importer des fichiers…**, ou les déposer sur la fenêtre) ; vous
pouvez aussi les copier dans le dossier de données (`~/.amiga-ports/banshee/adf` sur PC,
`Android/data/fr.eloane.port.banshee/files/adf` sur Android). Le portage ne télécharge jamais le jeu.

Aucune réédition officielle du jeu n'a été trouvée : on peut se le procurer en disquettes d'origine d'occasion.

Graphismes, niveaux, textes, musiques et bruitages sont ensuite convertis une seule fois depuis les disquettes, en une
minute environ, et vérifiés. Ils restent sur votre machine : `%APPDATA%\Banshee` sous Windows,
`~/Library/Application Support/Banshee` sous macOS, `~/.local/share/banshee` sous Linux, le stockage propre de
l'application sur Android. Les disquettes ne sont jamais modifiées.

## Construire et lancer

```
./gradlew run                    jouer ; disquettes dans ../adf, ~/.amiga-ports/banshee/adf ou -Padf=<dossier>
./gradlew test                   tests (ceux qui lisent les disquettes sont ignorés si elles sont absentes)
./gradlew checkDisks             trouver les disquettes, ou les faire importer, et les décrire
./gradlew extractAssets          convertir à nouveau les données, depuis -Pdisks=<dossier> s'il est donné
./gradlew releaseZip             la version Windows, avec son propre Java, dans build/distributions
./gradlew releaseInstaller -Ptype=msi  un installeur (Windows : WiX 3 dans le PATH)
./gradlew -p android assembleRelease   la version Android (SDK Android ; signée si android/keystore.properties existe)
```

| Option de `run` | Effet |
|---|---|
| `-Pbanshee.level=1..5` | commencer au niveau donné (5 = boss final) |
| `-Pbanshee.players=2` | commencer avec les deux joueurs |
| `-Pbanshee.cheat=true` | vies infinies (la triche d'origine) |

Java 21 (JDK) ; le wrapper Gradle est fourni. L'écran de démarrage, la lecture des disquettes, la décompression,
l'import, la fenêtre, les rendus, les manettes, le pad tactile et le son viennent
d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit), compilé avec le jeu, qui doit se trouver deux
dossiers plus haut, comme dans le dossier de travail du studio :

```bash
git clone https://github.com/guillaumemonet/amiga-port-kit.git ports/amiga-port-kit
git clone https://github.com/guillaumemonet/banshee-java.git ports/banshee-java/banshee-java
cd ports/banshee-java/banshee-java
./gradlew run          # Windows : gradlew.bat run
```

Lancé ainsi, le jeu garde ses données à côté du dépôt, jamais dedans : `../adf` (vos disquettes), `../extracted`
(fichiers décompressés) et `../assets` (données converties).

## Manuel

### Les commandes

| Action | Joueur 1 | Joueur 2 |
|---|---|---|
| voler | flèches | W A S D |
| tirer ; valider dans les menus (joueur 1) | espace | F |
| faire un looping (second bouton) | Entrée ou Alt | G |

| Touche | Effet |
|---|---|
| P | pause ; P ou le tir reprend la partie |
| Échap | quitter la partie et revenir au titre |
| F1 à F4, dans les menus | anglais, allemand, français, danois |
| F11 ou Alt+Entrée | plein écran |
| F12 | rendu suivant : pixels nets, lissé, scanlines, écran CRT |

Les touches du joueur 2 suivent leur place sur le clavier : Z Q S D, F et G sur un clavier AZERTY. Le second joueur
rejoint la partie en tirant, tant qu'il reste des crédits. Comme dans l'original, la plupart des autres lettres mettent
aussi en pause.

Les manettes marchent dès qu'elles sont branchées, pour le joueur 1 : stick ou croix pour voler, A pour tirer, B pour
le looping, Select pour la pause, Start pour quitter la partie.

Sur Android, le jeu se joue en paysage sur un pad tactile autour de l'image (croix ou stick à gauche, FIRE et LOOP à
droite, PAUSE en haut à droite, ESC en haut à gauche), un clavier ou une manette. OPTIONS ouvre les options pendant le
jeu, mis en attente : rendu, thème du pad, taille, opacité et vibration. Le bouton retour referme les options ; sinon il
demande confirmation avant de quitter.

### Les options du jeu

La page **Options** du menu principal est celle de l'original : commandes de chaque joueur, joueurs gardés à l'écran,
difficulté (Facile, Normal, Difficile) et partage des bonus. Comme dans l'original, Facile n'a ni la fin du jeu ni
l'inscription aux meilleurs scores. Les options durent jusqu'à la fermeture du jeu.

### Les triches

Ce sont celles de l'original, à taper dans les menus :

| Code | Effet |
|---|---|
| `FLEV17` puis Entrée | vies infinies ; pendant la partie, N ou F1 à F5 terminent alors le niveau |
| `I AM EXQUISITELY EVIL` puis Entrée | une surprise dans les meilleurs scores |

### Les meilleurs scores

Un score qui bat le huitième du tableau s'inscrit avec le nom du joueur, au clavier ou au stick. Le tableau est
gardé d'une session à l'autre dans le dossier des sauvegardes d'amiga-port-kit :
`~/.amiga-ports/banshee/saves/highscores.txt` sur PC (ou le dossier indiqué par la propriété système `port.saves.dir`),
le stockage propre de l'application sur Android. Sur PC, supprimer ce fichier fait revenir le tableau d'origine.

### L'affichage

L'écran **« Options »** du lanceur (cliquer sur « Options » ou appuyer sur O pendant le logo) règle fenêtre ou plein
écran, l'écran et sa résolution, la taille de la fenêtre, le rendu, l'agrandissement, pixels carrés ou image 4:3, et la
synchronisation. Pendant le jeu, F11 et F12 changent l'affichage. Les choix sont gardés dans
`~/.amiga-ports/banshee/display.properties`.

L'image tourne à 50 Hz, comme sur un Amiga PAL, et la logique à 25 pas par seconde, un toutes les deux images, comme
dans l'original. La fenêtre suit le rythme de l'écran quand elle le peut, pour un défilement fluide.

## Organisation du code

| Paquet | Contenu |
|---|---|
| `fr.eloane.banshee.boot` | démarrage : disquettes, première construction des données |
| `fr.eloane.banshee.extract` | conversion des données : images, niveaux, ennemis, panneau, polices, bruitages, musiques |
| `fr.eloane.banshee.engine` | le jeu : niveaux, joueurs, ennemis et leurs scripts, tirs, bonus, bruitages demandés |
| `fr.eloane.banshee.render` | l'image : décor, sprites, boss, effets de palette, panneau latéral |
| `fr.eloane.banshee.audio` | musiques et bruitages, sur la puce son d'amiga-port-kit |
| `fr.eloane.banshee.ui` | introduction, titre, menus, écran de jeu, fin, saisie du nom, fenêtre PC |

Les mêmes sources, dans `src/main/java`, donnent les versions PC et Android ; `android/` écarte les quatre classes
propres à un ordinateur (`Main`, `Boot`, `GameWindow`, `SetupWindow`) et ajoute sa propre activité.

Ce que les portages ont en commun vient d'amiga-port-kit : images de disquettes et leur identification (`kit-adf`,
`kit-data`), décompression RNC et lecture des exécutables (`kit-amiga`), fenêtre, pad tactile et images
(`kit-display`), Paula, musiques ProTracker et The Player 6.0 (`kit-audio`), écrans de démarrage (`kit-launcher`). Le
son de chaque pas du jeu part juste après lui, pour rester calé sur l'image.

## Fidélité

Le moteur est comparé à une référence qui exécute le comportement du programme d'origine. Cette référence et ses
enregistrements sont des outils de développement gardés hors de ce dépôt. À la dernière vérification :

- 18 parties sont identiques, sur une durée totale de 584 377 images : les quatre démonstrations livrées avec le jeu,
  dix parties scriptées (les cinq niveaux, à un et deux joueurs) et quatre autres pour Facile, Difficile, l'abandon et
  le passage d'un niveau au suivant. Joueurs, ennemis, tirs, scores et nombres aléatoires sont comparés à chaque
  image ;
- dans les 14 parties scriptées, les bruitages demandés sont les mêmes, au même moment ;
- 19 293 images tirées des démonstrations et des dix parties scriptées sont les mêmes, au pixel près.

`PipelineTest` vérifie la conversion à chaque lancement des tests, quand les disquettes sont présentes : chacun des
3 276 fichiers qui en sont tirés doit avoir l'empreinte attendue.

La comparaison se fait avec la référence, et non avec un Amiga : quand la référence est connue pour se tromper, voir
ci-dessous.

## Écarts connus

- le grand sprite affiché au départ d'un niveau manque ;
- la souris peut être choisie dans les options, mais ne fonctionne pas ;
- quand l'écran tremble, l'image bouge par pixels entiers ; l'original la déplace par demi-pixels ;
- les meilleurs scores sont gardés à la fermeture du jeu ;
- les cycles de couleurs, les éclairs, la vitesse des compteurs du panneau et la hauteur du son des moteurs suivent
  l'original, et non la référence, qui se trompait. La comparaison ne les couvre donc pas ;
- les temps de chargement des disquettes sont omis, et la durée des pages affichées pendant ce temps est approchée ;
- la musique de la saisie du nom commence au début du morceau ;
- restent à vérifier à l'œil et à l'oreille sur l'original : le son des moteurs, la séquence de fin de partie et la
  durée des pages de mission.

## Origine des sources

Aucun code source d'origine n'a été publié. Le portage a été écrit d'après le comportement du programme d'origine, lu
sur les disquettes du joueur et étudié par analyse (désassemblage compris) ; aucun octet de ce programme n'est inclus
dans ce dépôt. Les quelques tables de nombres compilées dans le programme sont lues sur les disquettes du joueur.

## Mentions légales et données du jeu

### Implémentation indépendante du moteur

Ce projet est une réimplémentation indépendante du moteur de *Banshee*, conçue pour reproduire le comportement du jeu
d'origine sur les plateformes modernes.

Le moteur a été écrit à partir du programme d'origine (voir [Origine des sources](#origine-des-sources)) et comparé avec
lui pas à pas, au travers d'une référence. Aucun code d'origine n'est repris : le dépôt ne contient ni code ni
exécutable du jeu d'origine, ni émulateur.

### Ayants droit

Une recherche des titulaires des droits a été menée en décembre 2026, à partir de sources publiques (encyclopédies,
presse, annonces des sociétés) et de recherches de marques (INPI, TMview) ; ce n'est pas un avis juridique :

- *Banshee* a été développé et édité en 1994 par **Core Design** (Derby, Royaume-Uni).
- Core Design est passé sous le contrôle d'**Eidos** en 1996. En 2006, son personnel et ses actifs ont été vendus à
  Rebellion ; d'après ces sources, la propriété intellectuelle est restée chez Eidos.
- Eidos a été racheté par **Square Enix** en 2009. En 2022, **Embracer Group** a racheté ses studios occidentaux, avec
  plus de 50 jeux du catalogue. La liste de ces jeux n'est pas publique.
- Le titulaire probable est donc Embracer Group, ou à défaut Square Enix ; nous n'avons rien trouvé qui permette de
  trancher. Aucune marque liée au jeu n'a été trouvée, ce qui ne rend pas le jeu libre de droits.

Si vous détenez les droits, ou savez qui les détient, ouvrez une *issue* ou contactez l'auteur : nous vous demanderons
volontiers votre autorisation, vous créditerons comme vous le souhaitez, ou retirerons le projet à votre demande. D'ici
là, toute demande de retrait sera suivie sans discussion.

### Fichiers du jeu d'origine

Ce projet nécessite des fichiers du jeu d'origine pour fonctionner.

**Les fichiers du jeu d'origine ne sont pas inclus dans ce projet.**

Chaque utilisateur doit se procurer et fournir ses propres fichiers de jeu auprès d'une source légalement autorisée.
Avant de télécharger ou d'utiliser ce moteur, l'utilisateur doit confirmer qu'il possède une copie du jeu d'origine
obtenue légalement.

Le portage est développé et testé uniquement sur des images de préservation de la version d'origine non modifiée (images
IPF de la Software Preservation Society, avec leur numéro SPS officiel). Il ne repose sur aucune version crackée ou
modifiée du jeu, et ne les prend pas en charge.

Ni le dépôt, ni le paquet PC, ni l'APK ne contiennent de données du jeu, et le portage ne les télécharge jamais. Les
données converties depuis les disquettes restent sur la machine de l'utilisateur.

Eloane Studio n'héberge, ne distribue ni ne fournit de copies non autorisées de données de jeu protégées par le droit
d'auteur.

### Captures d'écran

Les captures d'écran de ce README sont tirées de ce portage en fonctionnement, seulement pour illustrer le projet. Le
nom, le titre, les graphismes et tous les éléments d'origine du jeu qui y figurent restent la propriété de leurs auteurs
et ayants droit respectifs.

### Droits d'auteur et marques

Les noms, marques, graphismes, musiques, niveaux et autres éléments propriétaires de *Banshee* (© 1994 Core Design)
restent la propriété de leurs titulaires respectifs.

Ce projet est une implémentation indépendante et non officielle ; il n'est ni affilié, ni approuvé, ni soutenu par les
développeurs ou les éditeurs du jeu d'origine.

Ce projet est strictement non commercial. Si un ayant droit souhaite son retrait, il suffit d'ouvrir une *issue* ou de
contacter l'auteur.

### Licence

Le code de ce dépôt est sous [licence MIT](LICENSE). Elle ne couvre ni les données du jeu, que ce dépôt ne contient pas,
ni le nom et le logo d'Eloane Studio : voir
[branding/LICENSE.md](https://github.com/guillaumemonet/amiga-port-kit/blob/main/branding/LICENSE.md) dans
amiga-port-kit. Les bibliothèques livrées avec le jeu sont listées dans [THIRD-PARTY.md](THIRD-PARTY.md), et les
travaux dont certaines classes d'amiga-port-kit sont adaptées dans son propre
[THIRD-PARTY.md](https://github.com/guillaumemonet/amiga-port-kit/blob/main/THIRD-PARTY.md).

### Préservation

Ce projet a pour but de préserver le comportement technique et l'expérience de jeu des jeux vidéo classiques, tout en
les rendant accessibles sur les systèmes modernes.

Le moteur est fourni à des fins de compatibilité, de préservation et d'éducation.

## Crédits

Jeu d'origine : **Core Design** (1994) ; programmation Søren Hannibal, graphismes Jacob « Jade » Andersen, musiques et
bruitages Martin Iveson. Version Java : **[Guillaume Monet](https://github.com/guillaumemonet)**,
[Eloane Studio](https://studio.eloane.fr/). Écran de démarrage, lecture des disquettes, affichage et son :
[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit).
