export type AcademyLang = 'ar' | 'fr' | 'en' | 'es' | 'de' | 'tr';

export interface AcademyUiStrings {
  dir: 'rtl' | 'ltr';
  tabCours: string;
  tabLive: string;
  tabVideo: string;
  sectionLecons: string;
  sectionExercices: string;
  sectionExamens: string;
  examDevoirs: string;
  examLocal: string;
  examRegional: string;
  examNational: string;
  labelLevel: string;
  labelTrack: string;
  labelSubject: string;
  partialResourcesBadge: string;
  coverageNotice: string;
  offlineReadyBadge: string;
  offlineActiveBadge: string;
  showCorrection: string;
  hideCorrection: string;
  lessonExample: string;
  lessonObjectives: string;
  lessonPrerequisites: string;
  lessonIntro: string;
  lessonExplanation: string;
  lessonDefinitions: string;
  lessonWorkedExamples: string;
  lessonDiagramNote: string;
  lessonCommonMistakes: string;
  lessonSummary: string;
  lessonExercisesBtn: string;
  previousLesson: string;
  nextLesson: string;
  difficultyLabel: string;
  semesterPrefix: string;
  referencesTitle: string;
  externalPdfBadge: string;
  openPdfBtn: string;
  openLinkError: string;
  emptyCategory: string;
  allLessonsFilter: string;
  liveBadge: string;
  liveEmpty: string;
  liveStartPlus: string;
  liveStartButton: string;
  liveWatchBtn: string;
  liveViewersSuffix: string;
  liveEndBtn: string;
  liveFormTitle: string;
  liveFormLessonOptional: string;
  liveFormNoLesson: string;
  liveFormStreamUrlOptional: string;
  liveNoReplayNotice: string;
  liveP2pNotice: string;
  liveTurnUnavailableWarning: string;
  liveRecordingReadyNotice: string;
  liveRecordingUnsupportedNotice: string;
  liveBroadcasterActiveTitle: string;
  liveConnectedPeersLabel: string;
  liveUploadingLabel: string;
  liveUploadFailedMsg: string;
  liveViewerConnecting: string;
  liveViewerWaitHost: string;
  liveConnectingLabel: string;
  liveConnectionFailedError: string;
  livePermissionDeniedError: string;
  teacherPageCreateTitle: string;
  teacherPageEditTitle: string;
  teacherPageEditBtn: string;
  teacherPageNameLabel: string;
  teacherPageSubjectLabel: string;
  teacherPagePhotoOptional: string;
  teacherPageSaveBtn: string;
  teacherWaitingTitle: string;
  teacherWaitingBody: string;
  teacherCurrentLive: string;
  teacherPublishedReplays: string;
  teacherNoCurrentLive: string;
  teacherDeleteReplayBtn: string;
  consentPromptTitle: string;
  consentApproveBtn: string;
  consentDeclineBtn: string;
  consentDismissBtn: string;
  consentSaveFailedMsg: string;
  consentRetryBtn: string;
  videoEmpty: string;
  videoSearchHint: string;
  videoFilterAll: string;
  videoPlayBtn: string;
  videoNoUploadNote: string;
  authRequiredNotice: string;
  backLabel: string;
  closeLabel: string;
  cancelLabel: string;
}

const AR: AcademyUiStrings = {
  dir: 'rtl',
  tabCours: 'الدروس',
  tabLive: 'البث المباشر',
  tabVideo: 'الفيديو',
  sectionLecons: 'Leçons',
  sectionExercices: 'Exercices',
  sectionExamens: 'Examens',
  examDevoirs: 'Devoirs',
  examLocal: 'Examens locaux',
  examRegional: 'Examens régionaux',
  examNational: 'Examens nationaux',
  labelLevel: 'المستوى',
  labelTrack: 'الشعبة / المسلك',
  labelSubject: 'المادة',
  partialResourcesBadge: 'موارد جزئية',
  coverageNotice: 'برنامج IMI Academy v3 (متاح دون اتصال عبر الكاش المحلي لتقليل استهلاك الشبكة).',
  offlineReadyBadge: 'متاح بدون إنترنت',
  offlineActiveBadge: 'وضع عدم الاتصال (بيانات محفوظة محلياً)',
  showCorrection: 'Afficher la correction',
  hideCorrection: 'إخفاء التصحيح',
  lessonExample: 'مثال تطبيقي',
  lessonObjectives: 'الأهداف التعلّمية',
  lessonPrerequisites: 'المكتسبات القبلية',
  lessonIntro: 'تمهيد',
  lessonExplanation: 'الشرح المفصّل',
  lessonDefinitions: 'التعاريف والقواعد الأساسية',
  lessonWorkedExamples: 'أمثلة محلولة خطوة بخطوة',
  lessonDiagramNote: 'ملاحظة الرسم / المبيان',
  lessonCommonMistakes: 'أخطاء شائعة يجب تجنّبها',
  lessonSummary: 'خلاصة الدرس',
  lessonExercisesBtn: 'تمارين هذا الدرس',
  previousLesson: 'الدرس السابق',
  nextLesson: 'الدرس التالي',
  difficultyLabel: 'المستوى',
  semesterPrefix: 'الدورة',
  referencesTitle: 'مراجع خارجية',
  externalPdfBadge: 'PDF خارجي',
  openPdfBtn: 'فتح الملف',
  openLinkError: 'تعذر فتح الرابط الخارجي.',
  emptyCategory: 'لا توجد عناصر متاحة حالياً في هذا القسم.',
  allLessonsFilter: 'جميع الدروس',
  liveBadge: 'LIVE',
  liveEmpty: 'لا يوجد بث مباشر الآن',
  liveStartPlus: 'بدء بث مباشر',
  liveStartButton: 'ابدأ البث',
  liveWatchBtn: 'مشاهدة',
  liveViewersSuffix: 'مشاهد',
  liveEndBtn: 'إنهاء البث',
  liveFormTitle: 'عنوان الحصة (3 إلى 120 حرفاً)',
  liveFormLessonOptional: 'الدرس المرتبط (اختياري)',
  liveFormNoLesson: 'بدون درس محدد',
  liveFormStreamUrlOptional: 'رابط بث HTTPS خارجي (اختياري — اتركه فارغاً للبث المباشر عبر WebRTC)',
  liveNoReplayNotice: 'البث المجاني عبر WebRTC P2P يدعم حتى 6 مشاهدين متزامنين عبر STUN العمومي.',
  liveP2pNotice: 'بث WebRTC P2P مباشر (حد أقصى 6 مشاهدين متزامنين، خوادم STUN مجانية).',
  liveTurnUnavailableWarning: 'تنبيه: خادم TURN الوسيط غير مهيّأ حالياً — قد يفشل البث أو المشاهدة عبر شبكات الهاتف أو الجدران النارية المقيّدة (CGNAT).',
  liveRecordingReadyNotice: 'التسجيل المحلي المؤقت مدعوم على هذا المتصفح ويبقى خاصاً حتى تقرر بعد نهاية البث.',
  liveRecordingUnsupportedNotice: 'ملاحظة: التسجيل المحلي غير مدعوم على هذا المتصفح — سيعمل البث المباشر دون حفظ إعادة.',
  liveBroadcasterActiveTitle: 'بثك المباشر شغّال الآن (WebRTC P2P)',
  liveConnectedPeersLabel: 'المشاهدون المتصلون عبر P2P',
  liveUploadingLabel: 'جارٍ رفع الإعادة إلى Cloudinary…',
  liveUploadFailedMsg: 'تعذر رفع الإعادة. ملفك ما زال محفوظاً مؤقتاً ويمكنك إعادة المحاولة.',
  liveViewerConnecting: 'جارٍ الاتصال ببث الأستاذ عبر WebRTC…',
  liveViewerWaitHost: 'بانتظار إشارة الفيديو والصوت من جهاز الأستاذ (حتى 6 مشاهدين P2P).',
  liveConnectingLabel: 'جارٍ تهيئة اتصال البث المباشر…',
  liveConnectionFailedError: 'تعذر بدء البث المباشر. تم تحرير الكاميرا والميكروفون.',
  livePermissionDeniedError: 'يلزم السماح بالكاميرا والميكروفون لبدء البث.',
  teacherPageCreateTitle: 'إنشاء صفحة الأستاذ',
  teacherPageEditTitle: 'تعديل صفحة الأستاذ',
  teacherPageEditBtn: 'تعديل الصفحة',
  teacherPageNameLabel: 'اسم الأستاذ',
  teacherPageSubjectLabel: 'المادة',
  teacherPagePhotoOptional: 'رابط صورة الأستاذ HTTPS (اختياري)',
  teacherPageSaveBtn: 'حفظ صفحة الأستاذ',
  teacherWaitingTitle: 'بانتظار توثيق حساب الأستاذ',
  teacherWaitingBody: 'تم حفظ صفحتك. يمكنك بدء البث المباشر بعد اعتماد التوثيق من الإدارة.',
  teacherCurrentLive: 'البث المباشر الحالي',
  teacherPublishedReplays: 'التسجيلات المنشورة',
  teacherNoCurrentLive: 'لا يوجد بث مباشر حالياً لهذا الأستاذ.',
  teacherDeleteReplayBtn: 'حذف التسجيل',
  consentPromptTitle: 'هل تريد حفظ هذا الدرس ونشره في صفحتك وقسم الفيديو؟',
  consentApproveBtn: 'حفظ ونشر',
  consentDeclineBtn: 'حذف التسجيل',
  consentDismissBtn: 'تجاهل مؤقتاً (يبقى خاصاً)',
  consentSaveFailedMsg: 'تعذر حفظ التسجيل. لم يُنشر للجمهور بعد.',
  consentRetryBtn: 'إعادة المحاولة',
  videoEmpty: 'لم يُنشر أي تسجيل بعد',
  videoSearchHint: 'ابحث بالعنوان أو الأستاذ أو المادة…',
  videoFilterAll: 'الكل',
  videoPlayBtn: 'تشغيل الإعادة',
  videoNoUploadNote: 'يعرض قسم الفيديو إعادات البث المباشر الموافق على نشرها فقط.',
  authRequiredNotice: 'سجّل الدخول بالبريد الإلكتروني وكلمة المرور للوصول إلى هذه الميزة.',
  backLabel: 'رجوع',
  closeLabel: 'إغلاق',
  cancelLabel: 'إلغاء',
};

const FR: AcademyUiStrings = {
  dir: 'ltr',
  tabCours: 'Cours',
  tabLive: 'Live',
  tabVideo: 'Vidéo',
  sectionLecons: 'Leçons',
  sectionExercices: 'Exercices',
  sectionExamens: 'Examens',
  examDevoirs: 'Devoirs',
  examLocal: 'Examens locaux',
  examRegional: 'Examens régionaux',
  examNational: 'Examens nationaux',
  labelLevel: 'Niveau',
  labelTrack: 'Filière / Branche',
  labelSubject: 'Matière',
  partialResourcesBadge: 'Ressources partielles',
  coverageNotice: 'Programme IMI Academy v3 (disponible hors ligne via le cache local).',
  offlineReadyBadge: 'Prêt hors ligne',
  offlineActiveBadge: 'Mode hors ligne (données locales)',
  showCorrection: 'Afficher la correction',
  hideCorrection: 'Masquer la correction',
  lessonExample: 'Exemple',
  lessonObjectives: 'Objectifs pédagogiques',
  lessonPrerequisites: 'Prérequis',
  lessonIntro: 'Introduction',
  lessonExplanation: 'Explication détaillée',
  lessonDefinitions: 'Définitions et règles clés',
  lessonWorkedExamples: 'Exemples corrigés pas à pas',
  lessonDiagramNote: 'Schéma / Note graphique',
  lessonCommonMistakes: 'Erreurs fréquentes à éviter',
  lessonSummary: 'Synthèse',
  lessonExercisesBtn: 'Exercices de la leçon',
  previousLesson: 'Précédent',
  nextLesson: 'Suivant',
  difficultyLabel: 'Niveau',
  semesterPrefix: 'S',
  referencesTitle: 'Références externes',
  externalPdfBadge: 'PDF externe',
  openPdfBtn: 'Ouvrir le PDF',
  openLinkError: 'Impossible d’ouvrir le lien externe.',
  emptyCategory: 'Aucun élément disponible dans cette catégorie.',
  allLessonsFilter: 'Toutes les leçons',
  liveBadge: 'LIVE',
  liveEmpty: 'Aucun direct en cours',
  liveStartPlus: 'Démarrer un direct',
  liveStartButton: 'Démarrer le direct',
  liveWatchBtn: 'Regarder',
  liveViewersSuffix: 'spectateurs',
  liveEndBtn: 'Terminer le direct',
  liveFormTitle: 'Titre de la séance (3 à 120 caractères)',
  liveFormLessonOptional: 'Leçon associée (optionnel)',
  liveFormNoLesson: 'Aucune leçon précise',
  liveFormStreamUrlOptional: 'Lien HTTPS externe (optionnel — laisser vide pour WebRTC P2P)',
  liveNoReplayNotice: 'Direct WebRTC P2P gratuit : jusqu’à 6 spectateurs simultanés (STUN public).',
  liveP2pNotice: 'Diffusion WebRTC P2P directe (max 6 spectateurs simultanés, STUN gratuit).',
  liveTurnUnavailableWarning: 'Attention : aucun relais TURN n’est configuré — la diffusion peut échouer sur les réseaux mobiles restrictifs (CGNAT / pare-feu).',
  liveRecordingReadyNotice: 'Enregistrement local temporaire pris en charge — reste privé jusqu’à votre choix final.',
  liveRecordingUnsupportedNotice: 'Enregistrement local non supporté sur ce navigateur : direct sans rediffusion.',
  liveBroadcasterActiveTitle: 'Votre direct WebRTC P2P est actif',
  liveConnectedPeersLabel: 'Pairs P2P connectés',
  liveUploadingLabel: 'Envoi de la rediffusion vers Cloudinary…',
  liveUploadFailedMsg: 'Échec de l’envoi. Le fichier reste privé en mémoire pour réessayer.',
  liveViewerConnecting: 'Connexion au flux WebRTC du professeur…',
  liveViewerWaitHost: 'En attente du flux audio/vidéo du professeur (max 6 spectateurs P2P).',
  liveConnectingLabel: 'Initialisation du direct…',
  liveConnectionFailedError: 'Échec du démarrage du direct. Caméra et micro libérés.',
  livePermissionDeniedError: 'Autorisez la caméra et le micro pour démarrer le direct.',
  teacherPageCreateTitle: 'Créer une page professeur',
  teacherPageEditTitle: 'Modifier la page professeur',
  teacherPageEditBtn: 'Modifier la page',
  teacherPageNameLabel: 'Nom du professeur',
  teacherPageSubjectLabel: 'Matière',
  teacherPagePhotoOptional: 'Photo HTTPS (optionnel)',
  teacherPageSaveBtn: 'Enregistrer la page',
  teacherWaitingTitle: 'Vérification du compte professeur en attente',
  teacherWaitingBody: 'Votre page est enregistrée. Vous pourrez lancer un direct après validation.',
  teacherCurrentLive: 'Direct en cours',
  teacherPublishedReplays: 'Rediffusions publiées',
  teacherNoCurrentLive: 'Aucun direct actif pour ce professeur.',
  teacherDeleteReplayBtn: 'Supprimer la rediffusion',
  consentPromptTitle: 'Enregistrer et publier ce cours sur votre page et dans Vidéo ?',
  consentApproveBtn: 'Enregistrer et publier',
  consentDeclineBtn: 'Supprimer l’enregistrement',
  consentDismissBtn: 'Plus tard (reste privé)',
  consentSaveFailedMsg: 'Échec de l’enregistrement. La vidéo reste non publiée.',
  consentRetryBtn: 'Réessayer',
  videoEmpty: 'Aucune rediffusion publiée',
  videoSearchHint: 'Rechercher par titre, professeur ou matière…',
  videoFilterAll: 'Tous',
  videoPlayBtn: 'Lire la rediffusion',
  videoNoUploadNote: 'Vidéo affiche uniquement les rediffusions de directs approuvées par leur auteur.',
  authRequiredNotice: 'Connectez-vous par e-mail et mot de passe pour continuer.',
  backLabel: 'Retour',
  closeLabel: 'Fermer',
  cancelLabel: 'Annuler',
};

const EN: AcademyUiStrings = {
  ...FR,
  labelLevel: 'Level',
  labelTrack: 'Track',
  labelSubject: 'Subject',
  partialResourcesBadge: 'Partial resources',
  coverageNotice: 'IMI Academy v3 curriculum (available offline via local cache).',
  offlineReadyBadge: 'Offline ready',
  offlineActiveBadge: 'Offline mode (cached curriculum)',
  hideCorrection: 'Hide solution',
  lessonExample: 'Example',
  lessonObjectives: 'Learning objectives',
  lessonPrerequisites: 'Prerequisites',
  lessonIntro: 'Introduction',
  lessonExplanation: 'Detailed explanation',
  lessonDefinitions: 'Key definitions & rules',
  lessonWorkedExamples: 'Step-by-step worked examples',
  lessonDiagramNote: 'Diagram / Graph note',
  lessonCommonMistakes: 'Common mistakes to avoid',
  lessonSummary: 'Summary',
  lessonExercisesBtn: 'Lesson exercises',
  previousLesson: 'Previous',
  nextLesson: 'Next',
  difficultyLabel: 'Level',
  semesterPrefix: 'S',
  referencesTitle: 'External references',
  externalPdfBadge: 'External PDF',
  openPdfBtn: 'Open PDF',
  openLinkError: 'Could not open external link.',
  emptyCategory: 'No items available in this category.',
  allLessonsFilter: 'All lessons',
  liveEmpty: 'No live sessions right now',
  liveStartPlus: 'Start a live',
  liveStartButton: 'Start live',
  liveWatchBtn: 'Watch',
  liveViewersSuffix: 'viewers',
  liveEndBtn: 'End live',
  liveFormTitle: 'Session title (3–120 chars)',
  liveFormLessonOptional: 'Linked lesson (optional)',
  liveFormNoLesson: 'No specific lesson',
  liveFormStreamUrlOptional: 'External HTTPS stream URL (optional — leave empty for WebRTC P2P)',
  liveNoReplayNotice: 'Free WebRTC P2P live broadcast supports up to 6 concurrent viewers (public STUN).',
  liveP2pNotice: 'Live WebRTC P2P broadcast (up to 6 concurrent viewers, free STUN).',
  liveTurnUnavailableWarning: 'Warning: TURN relay is not configured — streaming may fail across restricted mobile networks, CGNAT, or strict firewalls.',
  liveRecordingReadyNotice: 'Local temporary recording is supported and stays private until you decide after ending.',
  liveRecordingUnsupportedNotice: 'Local recording is unsupported in this browser — live runs without replay saving.',
  liveBroadcasterActiveTitle: 'Your WebRTC P2P live stream is active',
  liveConnectedPeersLabel: 'Connected P2P viewers',
  liveUploadingLabel: 'Uploading replay to Cloudinary…',
  liveUploadFailedMsg: 'Upload failed. Your local recording remains private in memory to retry.',
  liveViewerConnecting: 'Connecting to teacher WebRTC stream…',
  liveViewerWaitHost: 'Waiting for teacher A/V feed (up to 6 P2P viewers).',
  liveConnectingLabel: 'Initializing live stream…',
  liveConnectionFailedError: 'Could not start live stream. Camera & mic released.',
  livePermissionDeniedError: 'Camera and microphone permissions are required.',
  teacherPageCreateTitle: 'Create teacher page',
  teacherPageEditTitle: 'Edit teacher page',
  teacherPageEditBtn: 'Edit page',
  teacherPageNameLabel: 'Teacher name',
  teacherPageSubjectLabel: 'Subject',
  teacherPagePhotoOptional: 'Photo HTTPS URL (optional)',
  teacherPageSaveBtn: 'Save teacher page',
  teacherWaitingTitle: 'Teacher verification pending',
  teacherWaitingBody: 'Your page is saved. You can start a live once verified.',
  teacherCurrentLive: 'Current live',
  teacherPublishedReplays: 'Published replays',
  teacherNoCurrentLive: 'No active live session right now.',
  teacherDeleteReplayBtn: 'Delete replay',
  consentPromptTitle: 'Save and publish this lesson to your page and Vidéo?',
  consentApproveBtn: 'Save and publish',
  consentDeclineBtn: 'Delete recording',
  consentDismissBtn: 'Later (keep private)',
  consentSaveFailedMsg: 'Failed to save recording. It remains unpublished.',
  consentRetryBtn: 'Retry',
  videoEmpty: 'No replays published yet',
  videoSearchHint: 'Search by title, teacher, or subject…',
  videoFilterAll: 'All',
  videoPlayBtn: 'Play replay',
  videoNoUploadNote: 'Vidéo shows only approved live broadcast replays.',
  authRequiredNotice: 'Sign in with email and password to continue.',
  backLabel: 'Back',
  closeLabel: 'Close',
  cancelLabel: 'Cancel',
};

const ES: AcademyUiStrings = {
  ...EN,
  labelLevel: 'Nivel',
  labelTrack: 'Rama',
  labelSubject: 'Asignatura',
  partialResourcesBadge: 'Recursos parciales',
  offlineReadyBadge: 'Disponible sin conexión',
  offlineActiveBadge: 'Modo sin conexión',
  hideCorrection: 'Ocultar corrección',
  lessonExample: 'Ejemplo',
  lessonObjectives: 'Objetivos',
  lessonPrerequisites: 'Requisitos previos',
  lessonIntro: 'Introducción',
  lessonExplanation: 'Explicación detallada',
  lessonDefinitions: 'Definiciones y reglas',
  lessonWorkedExamples: 'Ejemplos resueltos',
  lessonDiagramNote: 'Nota de diagrama',
  lessonCommonMistakes: 'Errores frecuentes',
  lessonSummary: 'Resumen',
  lessonExercisesBtn: 'Ejercicios',
  previousLesson: 'Anterior',
  nextLesson: 'Siguiente',
  referencesTitle: 'Referencias externas',
  openPdfBtn: 'Abrir PDF',
  liveEmpty: 'No hay directos en curso',
  liveStartPlus: 'Iniciar directo',
  liveStartButton: 'Iniciar directo',
  liveWatchBtn: 'Ver',
  liveEndBtn: 'Finalizar',
  liveTurnUnavailableWarning: 'Aviso: el servidor TURN no está configurado — la transmisión puede fallar en redes móviles restrictivas (CGNAT).',
  teacherPageEditTitle: 'Editar página del profesor',
  teacherPageEditBtn: 'Editar página',
  videoEmpty: 'Aún no hay repeticiones publicadas',
  videoFilterAll: 'Todos',
  videoPlayBtn: 'Reproducir',
  backLabel: 'Atrás',
  closeLabel: 'Cerrar',
  cancelLabel: 'Cancelar',
};

const DE: AcademyUiStrings = {
  ...EN,
  labelLevel: 'Stufe',
  labelTrack: 'Zweig',
  labelSubject: 'Fach',
  partialResourcesBadge: 'Teilressourcen',
  offlineReadyBadge: 'Offline verfügbar',
  offlineActiveBadge: 'Offline-Modus',
  hideCorrection: 'Lösung verbergen',
  lessonExample: 'Beispiel',
  lessonObjectives: 'Lernziele',
  lessonPrerequisites: 'Voraussetzungen',
  lessonIntro: 'Einführung',
  lessonExplanation: 'Ausführliche Erklärung',
  lessonDefinitions: 'Definitionen & Regeln',
  lessonWorkedExamples: 'Gelöste Beispiele',
  lessonDiagramNote: 'Diagramm-Hinweis',
  lessonCommonMistakes: 'Häufige Fehler',
  lessonSummary: 'Zusammenfassung',
  lessonExercisesBtn: 'Übungen',
  previousLesson: 'Zurück',
  nextLesson: 'Weiter',
  referencesTitle: 'Externe Quellen',
  openPdfBtn: 'PDF öffnen',
  liveEmpty: 'Kein Live-Kurs aktiv',
  liveStartPlus: 'Live starten',
  liveStartButton: 'Live starten',
  liveWatchBtn: 'Ansehen',
  liveEndBtn: 'Beenden',
  liveTurnUnavailableWarning: 'Hinweis: Kein TURN-Relay konfiguriert — die Übertragung kann in restriktiven Mobilfunknetzen (CGNAT) fehlschlagen.',
  teacherPageEditTitle: 'Lehrerseite bearbeiten',
  teacherPageEditBtn: 'Seite bearbeiten',
  videoEmpty: 'Noch keine Aufzeichnungen veröffentlicht',
  videoFilterAll: 'Alle',
  videoPlayBtn: 'Wiedergeben',
  backLabel: 'Zurück',
  closeLabel: 'Schließen',
  cancelLabel: 'Abbrechen',
};

const TR: AcademyUiStrings = {
  ...EN,
  labelLevel: 'Seviye',
  labelTrack: 'Alan',
  labelSubject: 'Ders',
  partialResourcesBadge: 'Kısmi kaynak',
  offlineReadyBadge: 'Çevrimdışı hazır',
  offlineActiveBadge: 'Çevrimdışı mod',
  hideCorrection: 'Çözümü gizle',
  lessonExample: 'Örnek',
  lessonObjectives: 'Öğrenme hedefleri',
  lessonPrerequisites: 'Ön koşullar',
  lessonIntro: 'Giriş',
  lessonExplanation: 'Detaylı anlatım',
  lessonDefinitions: 'Tanımlar ve kurallar',
  lessonWorkedExamples: 'Çözümlü örnekler',
  lessonDiagramNote: 'Şema notu',
  lessonCommonMistakes: 'Sık yapılan hatalar',
  lessonSummary: 'Özet',
  lessonExercisesBtn: 'Alıştırmalar',
  previousLesson: 'Önceki',
  nextLesson: 'Sonraki',
  referencesTitle: 'Dış kaynaklar',
  openPdfBtn: 'PDF aç',
  liveEmpty: 'Şu anda canlı yayın yok',
  liveStartPlus: 'Canlı başlat',
  liveStartButton: 'Yayını başlat',
  liveWatchBtn: 'İzle',
  liveEndBtn: 'Bitir',
  liveTurnUnavailableWarning: 'Uyarı: TURN aktarım sunucusu yapılandırılmadı — kısıtlı mobil ağlarda (CGNAT) yayın başarısız olabilir.',
  teacherPageEditTitle: 'Öğretmen sayfasını düzenle',
  teacherPageEditBtn: 'Sayfayı düzenle',
  videoEmpty: 'Henüz yayınlanmış tekrar yok',
  videoFilterAll: 'Tümü',
  videoPlayBtn: 'Oynat',
  backLabel: 'Geri',
  closeLabel: 'Kapat',
  cancelLabel: 'İptal',
};

export const ACADEMY_I18N: Record<AcademyLang, AcademyUiStrings> = {
  ar: AR,
  fr: FR,
  en: EN,
  es: ES,
  de: DE,
  tr: TR,
};
