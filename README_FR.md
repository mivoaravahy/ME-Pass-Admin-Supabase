# ME Pass Admin — projet Android

Ce projet enveloppe le fichier `index.html` fourni dans une application Android WebView. Le fichier HTML est intégré sans modification.

## Générer l'APK et l'AAB de test gratuitement avec GitHub Actions

1. Connectez-vous à GitHub et créez un dépôt vide nommé `ME-Pass-Admin-Android`.
2. Sur GitHub, choisissez **Add file > Upload files** et téléversez tout le contenu de ce dossier (y compris le dossier caché `.github`).
3. Validez l'envoi sur la branche `main`.
4. Ouvrez l'onglet **Actions** et sélectionnez **Build ME Pass Admin Android**.
5. Si le workflow ne démarre pas automatiquement, cliquez sur **Run workflow**.
6. Attendez la fin du build, ouvrez l'exécution réussie et téléchargez l'artefact **ME-Pass-Admin-Android-test**. Il contient l'APK et l'AAB de débogage.

## Publication sur Google Play

Les fichiers générés par le workflow sont des builds de test signés en debug. Ils ne sont pas destinés à être publiés sur Google Play. La publication exige un build `release` signé avec une clé privée de signature. Créez et conservez cette clé en lieu sûr ; ne la téléversez jamais dans le dépôt GitHub.

## Configuration

- Nom : ME Pass Admin
- Identifiant Android : `mg.mivoara.mepassadmin`
- Version : 1.0 (versionCode 1)
- Android minimum : 6.0 (API 23)

Le contenu HTML a été intégré tel que fourni. Les fonctions nécessitant un serveur, des autorisations ou des API externes peuvent demander des adaptations. L'application utilise une WebView locale et active JavaScript et DOM Storage pour le fonctionnement du site.

## Synchronisation en ligne (Supabase)

Les données (liste des accès, profil créateur, poèmes ajoutés/modifiés/supprimés) sont copiées en ligne dans Supabase et mises à jour en direct sur tous les téléphones connectés au **même compte**.

1. Dans Supabase, ouvrez **SQL Editor**, collez le contenu de `supabase_setup.sql` et cliquez sur **Run**.
2. Dans **Authentication > Sign In / Providers > Email**, désactivez **Confirm email** pour les tests.
3. Construisez et installez l'application. Au premier lancement, créez un compte (e-mail + mot de passe). Sur un autre téléphone, connectez-vous avec le **même e-mail et mot de passe**.
4. La pastille ☁ en bas à gauche indique l'état (vert = à jour, orange = en attente / hors-ligne) et permet de se déconnecter.

Fichiers ajoutés : `app/src/main/assets/sync.js` (logique de synchronisation) et `app/src/main/assets/supabase.min.js` (bibliothèque supabase-js 2.119.2). L'URL et la clé publique sont en haut de `sync.js`.

Non synchronisés (propres à chaque téléphone) : code PIN, empreinte, thème, langue.

## Rappel check-in + widget

- **Notification** : toutes les heures, de 6 h à 23 h, tant que le check-in du jour n'est pas fait, une notification apparaît dans la barre de notifications du téléphone (même application fermée). Elle a un bouton « J'ai fait le check-in » : un appui l'enregistre et arrête les rappels du jour. Les heures se changent dans `CheckinStore.kt` (`START_HOUR`, `END_HOUR`).
- **Widget** : appui long sur l'écran d'accueil > Widgets > « Check-in ME Pass ». Il montre 7 jours (4 jours passés, aujourd'hui, 2 jours à venir), la série en cours et le bouton « J'ai fait le check-in ».
- Android 13 et plus : accepter l'autorisation « Notifications » au premier lancement.
- Pour couper les rappels : Paramètres Android > Applications > ME Pass Admin > Notifications > « Rappel check-in ME Pass ».
