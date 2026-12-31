<template>
  <div class="main-content">

    <activity-list :span="6" />

  </div>
</template>

<script>
import ActivityList from "@/components/ActivityList";

export default {
  name: "Activity",
  components: {
    ActivityList
  }
}
</script>

<style scoped>

</style>
