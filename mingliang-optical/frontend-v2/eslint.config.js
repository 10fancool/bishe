import vue from 'eslint-plugin-vue'
import parser from 'vue-eslint-parser'

export default [
  { ignores: ['**/dist*/**', '**/node_modules/**', '**/.tmp*/**'] },
  {
    files: ['**/*.{js,mjs,vue}'],
    rules: {
      'no-debugger': 'error',
      'no-dupe-keys': 'error',
      'no-unreachable': 'error'
    }
  },
  {
    files: ['**/*.vue'],
    languageOptions: { parser, parserOptions: { ecmaVersion: 'latest', sourceType: 'module' } },
    plugins: { vue },
    rules: {
      'vue/no-dupe-keys': 'error',
      'vue/no-duplicate-attributes': 'error',
      'vue/no-parsing-error': 'error',
      'vue/valid-v-for': 'error',
      'vue/valid-v-model': 'error'
    }
  }
]
