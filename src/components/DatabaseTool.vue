<script setup>
import ConnectionWorkbench from './ConnectionWorkbench.vue'
import { useDatabasePlugin } from '@/composables/useDatabasePlugin'
import { useDatabaseConnection } from '@/composables/useDatabaseConnection'
</script>

<template>
  <ConnectionWorkbench db client="DBX" title="数据库外挂连接" :use-plugin="useDatabasePlugin" :use-connection="useDatabaseConnection"/>
</template>
