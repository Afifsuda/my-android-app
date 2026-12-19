// Registry & state aktif untuk template yang dimuat dari folder templates/
const PROJECT_TEMPLATES = window.PROJECT_TEMPLATES || {};

let activeProjectType = 'kotlin';
const projectFiles = { ...PROJECT_TEMPLATES.kotlin.files };
const defaultPath = PROJECT_TEMPLATES.kotlin.defaultPath;
const projectFolders = new Set(PROJECT_TEMPLATES.kotlin.folders);
const expandedFolders = new Set(PROJECT_TEMPLATES.kotlin.expandedFolders);
