-- Allow standalone Android-local virtual category creation plans.
ALTER TABLE fm_agent_plan
    DROP CHECK chk_fm_agent_plan_action;

ALTER TABLE fm_agent_plan
    ADD CONSTRAINT chk_fm_agent_plan_action CHECK (
        action_type IN (
            'SEARCH', 'RENAME', 'MOVE', 'MOVE_TO_TRASH', 'TOGGLE_FAVORITE',
            'CREATE_VIRTUAL_CATEGORY',
            'ADD_TO_VIRTUAL_CATEGORY', 'REMOVE_FROM_VIRTUAL_CATEGORY',
            'CLEANUP_SUGGESTION', 'ANSWER_ONLY'
        )
    );
